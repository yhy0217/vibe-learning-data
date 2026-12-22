package com.faire.carts.producers

import com.faire.carts.availability.CartItemAvailabilityRules.UnavailableReason
import com.faire.carts.persistence.BackInStockNotificationQueries
import com.faire.carts.persistence.DbProductOptionTable
import com.faire.carts.producers.CartsProducersBatchSizes.CART_ITEMS_BATCH_SIZE
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.common.filterNotNullKeys
import com.faire.common.mapNotNullToSet
import com.faire.common.mapNotNullValues
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.session.SessionData
import com.faire.enrichment.products.producers.BackInStockUserSubscriptionTileStatus
import com.faire.enrichment.products.producers.BackInStockUserSubscriptionTileStatus.CAN_SUBSCRIBE_ON_TILE
import com.faire.enrichment.products.producers.BackInStockUserSubscriptionTileStatus.INELIGIBLE
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.CartItemV2
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemIssue.Reason.PRODUCT_OUT_OF_STOCK
import com.faire.proto.data.Product
import com.faire.yawn.project.YawnProjections
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BackInStockNotificationStatusProducer @Inject constructor(
    private val transactor: Transactor,
) : Producer {
    @Produces
    fun produces(
        sessionData: SessionData,
        @Batched(CART_ITEMS_BATCH_SIZE) cartItemsByToken: Map<Token<CART_ITEM>, CartItemV2>,
        cartItemIssueReasonsByCartItemToken: Map<Token<CART_ITEM>, List<CartItemIssue.Reason>>,
        unavailableCartItemReasons: Map<Token<CART_ITEM>, UnavailableReason>,
    ): Map<Token<PRODUCT>, BackInStockUserSubscriptionTileStatus> {
        val userToken = sessionData.userToken ?: return mapOf()

        // Only single-option products are eligible, so we can skip all others
        val productTokensToGetStatusForToProductOptionTokens = cartItemsByToken.values
            .filter { it.productCollectionToken == null }
            .groupBy { it.productToken!!.toToken<PRODUCT>() }
            .mapNotNullValues { (_, cartItems) -> cartItems.singleOrNull() }
            .filter { (_, cartItem) ->
                val cartItemToken = cartItem.token!!.toToken<CART_ITEM>()
                val persistedReasons = cartItemIssueReasonsByCartItemToken[cartItemToken]?.toSet() ?: setOf()
                val isLiveOos = unavailableCartItemReasons[cartItemToken] == UnavailableReason.OUT_OF_STOCK

                PRODUCT_OUT_OF_STOCK in persistedReasons || isLiveOos
            }.mapValues { (_, cartItem) -> cartItem.productOptionToken!!.toToken<PRODUCT_OPTION>() }

        return transactor.callPrimaryReadOnly { session ->
            getBackInStockSubscriptionState(session, userToken, productTokensToGetStatusForToProductOptionTokens)
        }
    }

    private fun getBackInStockSubscriptionState(
        session: ReadSession,
        userToken: Token<USER>,
        productOptionTokensByProductToken: Map<Token<PRODUCT>, Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT>, BackInStockUserSubscriptionTileStatus> {
        val productTokensByProductOptionTokens = productOptionTokensByProductToken.entries.associate { it.value to it.key }
        val productTokens = productOptionTokensByProductToken.keys

        val eligibleProductTokens = session.createYawnProjectedCriteria(DbProductOptionTable) { productOptions ->
            addIn(productOptions.productToken, productTokens)

            join(productOptions.product) { products ->
                addEq(products.state, Product.State.SALES_PAUSED)
            }

            project(YawnProjections.pair(YawnProjections.groupBy(productOptions.productToken), YawnProjections.count(productOptions.token)))
        }.list().asSequence().filter { (_, count) -> count == 1L }.mapToSet { it.first }

        val ineligibleTokens = productTokens - eligibleProductTokens

        val eligibleProductOptionTokens = eligibleProductTokens.mapNotNullToSet { productOptionTokensByProductToken[it] }
        val productTokensWithStatuses = BackInStockNotificationQueries.getBackInStockNotificationStatusForUserByEventIdentifier(
            session = session,
            recipientIdentifier = userToken.id,
            eventIdentifiers = eligibleProductOptionTokens.map { it.id },
        ).entries.associate { (productOptionTokenString, isActiveSubscription) ->
            val productToken = productTokensByProductOptionTokens[productOptionTokenString.toToken()]
            productToken to BackInStockUserSubscriptionTileStatus.fromBoolean(isActiveSubscription)
        }.filterNotNullKeys() + ineligibleTokens.associateWith { INELIGIBLE }

        val eligibleProductTokensWithoutStatuses = eligibleProductTokens - productTokensWithStatuses.keys
        return productTokensWithStatuses + eligibleProductTokensWithoutStatuses.associateWith { CAN_SUBSCRIBE_ON_TILE }
    }
}
