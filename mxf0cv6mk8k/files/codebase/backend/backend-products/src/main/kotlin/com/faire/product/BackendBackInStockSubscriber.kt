// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.api.ApiException.Companion.notFound
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.DbEventSubscription
import com.faire.events.EventSubscriptionQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.delisting.AdminDelistedProductQueries
import com.faire.proto.data.EventSubscriptionType
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.users.UserQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.INVENTORY)

@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class BackendBackInStockSubscriber @Inject constructor(
    private val eventSubscriptionFactory: DbEventSubscription.Factory,
    private val transactor: Transactor,
    private val backInStockSubscribedNotifier: BackInStockSubscribedNotifier,
) : BackInStockSubscriber {
    override fun watchProduct(retailerToken: Token<RETAILER>, userToken: Token<USER>, productToken: Token<PRODUCT>) {
        val createdOrReactivated = transactor.callPrimary { session ->
            if (!UserQueries.existsWithToken(session, userToken)) {
                throw notFound(entityToken = userToken, message = "User $userToken does not exist")
            }

            if (!isProductEligibleForWatch(session, productToken)) {
                throw notFound(entityToken = productToken, message = "Product $productToken does not exist")
            }

            watch(session, userToken.id, productToken.id)
        }
        if (createdOrReactivated) {
            notifySubscribed(
                userToken = userToken,
                retailerToken = retailerToken,
                productToken = productToken,
                productOptionToken = null,
            )
        }
    }

    override fun watchProductOption(
        retailerToken: Token<RETAILER>,
        userToken: Token<USER>,
        productOptionToken: Token<PRODUCT_OPTION>,
    ) {
        val productToken = transactor.callPrimary { session ->
            if (!UserQueries.existsWithToken(session, userToken)) {
                throw notFound(entityToken = userToken, message = "User $userToken does not exist")
            }

            val dbProductOption = ProductOptionQueries.findByTokenOrNull(session, productOptionToken)
            if (dbProductOption == null ||
                dbProductOption.states.lifecycleState != PUBLISHED ||
                !isProductEligibleForWatch(session, dbProductOption.productToken)
            ) {
                throw notFound(
                    entityToken = productOptionToken,
                    message = "Product option $productOptionToken does not exist",
                )
            }

            if (watch(session, userToken.id, productOptionToken.id)) {
                dbProductOption.productToken
            } else {
                null
            }
        }
        if (productToken != null) {
            notifySubscribed(
                userToken = userToken,
                retailerToken = retailerToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
            )
        }
    }

    override fun unwatchProductOption(
        retailerToken: Token<RETAILER>,
        userToken: Token<USER>,
        productOptionToken: Token<PRODUCT_OPTION>,
    ) {
        transactor.callPrimary { session ->
            val dbProductOption = ProductOptionQueries.findByTokenOrNull(session, productOptionToken)
                ?: throw notFound(entityToken = productOptionToken, message = "Product option $productOptionToken does not exist")

            // unwatch notifications both by the product option token as well as the corresponding product token
            unwatch(session, listOf(userToken.id), listOf(productOptionToken.id, dbProductOption.productToken.id))
        }
    }

    override fun getProductOptionsWithExistingSubscription(
        retailerToken: Token<RETAILER>,
        userToken: Token<USER>,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Set<String> {
        return transactor.callReplicaReadOnly { session ->
            val validProductOptionTokens = ProductOptionQueries.filterExistingTokens(session, productOptionTokens)

            EventSubscriptionQueries.getIncompleteSubscriptions(
                session = session,
                eventType = EventSubscriptionType.BACK_IN_STOCK,
                recipientIdentifiers = listOf(userToken.id),
                eventIdentifiers = validProductOptionTokens.map { it.id },
            )
        }
    }

    private fun isProductEligibleForWatch(session: ReadSession, productToken: Token<PRODUCT>): Boolean {
        return ProductQueries.getProductState(session, productToken)?.lifecycleState == PUBLISHED &&
            !AdminDelistedProductQueries.isProductDelisted(session, productToken)
    }

    private fun notifySubscribed(
        userToken: Token<USER>,
        retailerToken: Token<RETAILER>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>?,
    ) {
        try {
            backInStockSubscribedNotifier.notifySubscribed(
                userToken = userToken,
                retailerToken = retailerToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
            )
        } catch (e: Exception) {
            logger.warn(
                e,
                "Failed to notify Braze of back-in-stock subscription",
                CustomLogDetails.metadata(
                    "userToken" to userToken.id,
                    "retailerToken" to retailerToken.id,
                    "productToken" to productToken.id,
                    "productOptionToken" to (productOptionToken?.id ?: ""),
                ),
            )
        }
    }

    private fun watch(
        session: WriteSession,
        recipientIdentifier: String,
        eventIdentifier: String,
    ): Boolean {
        val incompleteSubscriptions = EventSubscriptionQueries.incompleteSubscriptions(
            session = session,
            eventType = EventSubscriptionType.BACK_IN_STOCK,
            recipientIdentifiers = listOf(recipientIdentifier),
            eventIdentifiers = listOf(eventIdentifier),
        )
        val incompleteDeletedSubscription = incompleteSubscriptions.firstOrNull { it.deletedByRecipient }

        if (incompleteDeletedSubscription == null) {
            if (incompleteSubscriptions.firstOrNull { !it.deletedByRecipient } == null) {
                eventSubscriptionFactory.create(
                    session,
                    EventSubscriptionType.BACK_IN_STOCK,
                    eventIdentifier,
                    recipientIdentifier,
                )
                return true
            }
            return false
        }

        incompleteDeletedSubscription.deletedByRecipient = false
        session.update(incompleteDeletedSubscription)
        return true
    }

    private fun unwatch(
        session: WriteSession,
        recipientIdentifiers: List<String>,
        eventIdentifiers: List<String>,
    ) {
        val incompleteSubscriptions = EventSubscriptionQueries.incompleteSubscriptionsWithoutRecipientAction(
            session = session,
            eventType = EventSubscriptionType.BACK_IN_STOCK,
            recipientIdentifiers = recipientIdentifiers,
            eventIdentifiers = eventIdentifiers,
        )

        for (incompleteSubscription in incompleteSubscriptions) {
            incompleteSubscription.deletedByRecipient = true
            session.update(incompleteSubscription)
        }
    }
}
