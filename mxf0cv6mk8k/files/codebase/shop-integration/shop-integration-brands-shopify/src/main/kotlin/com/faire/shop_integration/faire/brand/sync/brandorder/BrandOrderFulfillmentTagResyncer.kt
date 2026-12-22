package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_BRAND_ORDER_FULFILLMENT_TAG_RESYNC_261130
import com.faire.shop_integration.converters.ConversionConstants
import com.faire.shop_integration.converters.toFulfillmentTag
import com.faire.shop_integration.faire.brand.FaireBrandOrderExternalState
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.shop_integration.faire.brand.sync.ShopifySyncJobValidationHelper
import com.faire.shop_integration.syncpos.PosCredentials
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGraphQLOrderTaggingClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

private val TERMINAL_STATES = setOf(FaireBrandOrderExternalState.DELIVERED, FaireBrandOrderExternalState.CANCELED)

/**
 * Keeps the fulfillment-source tag on an existing Shopify order aligned with the Faire brand order's current
 * `fulfilledBy`. The tag is first written at create time by `FaireToShopifyBrandOrderConverter`; this covers flips
 * that happen after the Shopify order exists.
 */
@Singleton
internal class BrandOrderFulfillmentTagResyncer @Inject internal constructor(
    private val transactor: Transactor,
    private val shopifyGraphQLOrderTaggingClient: ShopifyGraphQLOrderTaggingClient,
    private val settings: Settings,
) {
    fun isRolledOutFor(brandToken: Token<BRAND>): Boolean =
        settings.get(brandToken, ENABLE_SHOPIFY_BRAND_ORDER_FULFILLMENT_TAG_RESYNC_261130)

    fun resyncTag(brandOrderMatchId: Id<DbFaireBrandOrderMatch>, brandToken: Token<BRAND>) {
        if (!isRolledOutFor(brandToken)) return

        val decision = transactor.callPrimaryReadOnly { session ->
            val dbOrderMatch = FaireBrandOrderMatchQueries.findByIdOrNull(session, brandOrderMatchId)
                ?: return@callPrimaryReadOnly null
            val dbPosOrder = dbOrderMatch.pos_order ?: return@callPrimaryReadOnly null
            if (dbPosOrder.cancelledAt != null) return@callPrimaryReadOnly null

            val dbBrandOrder = dbOrderMatch.brand_order
            if (dbBrandOrder.state in TERMINAL_STATES) return@callPrimaryReadOnly null

            ShopifySyncJobValidationHelper.validateBrandLinkFromBrandLinkToken(session, dbOrderMatch.brand_link.token)

            val posCredentials = dbOrderMatch.brand_link.pos_link.credentialsOrNull()
            if (posCredentials == null) {
                logger.warn(
                    message = "No POS credentials for brand order match, skipping fulfillment tag resync",
                    metadata = mapOf("brandOrderMatchId" to brandOrderMatchId),
                )
                return@callPrimaryReadOnly null
            }

            val desiredTag = dbBrandOrder.fulfilledBy.toFulfillmentTag()
            FulfillmentTagSwapDecision(
                posCredentials = posCredentials,
                orderExternalId = dbPosOrder.external_id,
                tagToAdd = desiredTag,
                tagToRemove = (ConversionConstants.FULFILLMENT_TAGS - desiredTag).single(),
            )
        } ?: return

        shopifyGraphQLOrderTaggingClient.addTag(decision.posCredentials, decision.orderExternalId, decision.tagToAdd)
        shopifyGraphQLOrderTaggingClient.removeTag(decision.posCredentials, decision.orderExternalId, decision.tagToRemove)
    }

    private data class FulfillmentTagSwapDecision(
        val posCredentials: PosCredentials,
        val orderExternalId: String,
        val tagToAdd: String,
        val tagToRemove: String,
    )
}
