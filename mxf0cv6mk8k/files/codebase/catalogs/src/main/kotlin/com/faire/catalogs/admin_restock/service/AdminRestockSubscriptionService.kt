package com.faire.catalogs.admin_restock.service

import com.faire.api.ApiException
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.restock.entities.DbAdminRestockNotification
import com.faire.catalogs.persistence.restock.queries.AdminRestockNotificationQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.persistence.Transactor
import com.faire.slack.SlackClient
import com.faire.users.InternalUserInformationClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Subscribes an admin to the one-time restock of a product option on behalf of a retailer. Subscribing again while
 * a subscription for the same admin, retailer and product option is still active does nothing. A product can stand
 * in for the option only when it has exactly one option that is not soft-deleted.
 */
@Singleton
internal class AdminRestockSubscriptionService @Inject constructor(
    private val transactor: Transactor,
    private val internalUserInformationClient: InternalUserInformationClient,
    private val slackClient: SlackClient,
    private val adminRestockNotificationFactory: DbAdminRestockNotification.Factory,
) {
    fun subscribe(
        adminUserToken: Token<USER>,
        retailerToken: Token<RETAILER>,
        productOptionToken: Token<PRODUCT_OPTION>,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val productOption = ProductOptionQueries.findByTokenOrNull(session, productOptionToken)
            if (productOption == null || productOption.states.isDeleted) {
                throw ApiException.notFound(productOptionToken, "Product option $productOptionToken not found")
            }
        }
        val slackUserId = findSlackUserId(adminUserToken)

        transactor.callPrimary { session ->
            val existing = AdminRestockNotificationQueries.findActive(
                session = session,
                adminUserToken = adminUserToken,
                retailerToken = retailerToken,
                productOptionToken = productOptionToken,
            )
            if (existing == null) {
                adminRestockNotificationFactory.create(
                    session = session,
                    adminUserToken = adminUserToken,
                    slackUserId = slackUserId,
                    retailerToken = retailerToken,
                    productOptionToken = productOptionToken,
                )
            }
        }
    }

    fun subscribeToOnlyOption(
        adminUserToken: Token<USER>,
        retailerToken: Token<RETAILER>,
        productToken: Token<PRODUCT>,
    ): Token<PRODUCT_OPTION> {
        val productOptionToken = findOnlyNonDeletedOptionToken(productToken)
        subscribe(
            adminUserToken = adminUserToken,
            retailerToken = retailerToken,
            productOptionToken = productOptionToken,
        )
        return productOptionToken
    }

    private fun findOnlyNonDeletedOptionToken(productToken: Token<PRODUCT>): Token<PRODUCT_OPTION> {
        val optionTokens = transactor.callPrimaryReadOnly { session ->
            val product = ProductQueries.findByTokenOrNull(session, productToken)
            if (product == null || product.states.isDeleted) {
                throw ApiException.notFound(productToken, "Product $productToken not found")
            }
            ProductOptionQueries.findNonDeletedOptionTokensByProductToken(session, productToken)
        }
        return when (optionTokens.size) {
            0 -> throw ApiException.badRequest(
                message = "Product $productToken has no options to subscribe to",
                entityToken = productToken,
            )
            1 -> optionTokens.single()
            else -> throw ApiException.badRequest(
                message = "Product $productToken has ${optionTokens.size} options. Enter one of these product " +
                    "option tokens instead: ${optionTokens.joinToString { it.id }}",
                entityToken = productToken,
            )
        }
    }

    private fun findSlackUserId(adminUserToken: Token<USER>): String {
        val email = internalUserInformationClient.getUserInformationByTokenRequest(adminUserToken).emailAddress
            ?: throw ApiException.badRequest("No email address found for admin user $adminUserToken")
        return slackClient.getUserByEmail(email).id
    }
}
