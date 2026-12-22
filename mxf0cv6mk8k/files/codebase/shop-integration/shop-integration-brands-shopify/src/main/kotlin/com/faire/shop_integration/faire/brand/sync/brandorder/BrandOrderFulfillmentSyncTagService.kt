package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.faire.brand.order_match.BrandOrderFulfillmentSyncStatusQueries
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.shop_integration.faire.brand.sync.ShopifySyncJobValidationHelper
import com.faire.shop_integration.syncpos.PosCredentials
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGraphQLOrderTaggingClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)

@Singleton
internal class BrandOrderFulfillmentSyncTagService @Inject internal constructor(
    private val transactor: Transactor,
    private val shopifyGraphQLOrderTaggingClient: ShopifyGraphQLOrderTaggingClient,
    private val settings: Settings,
) {
    companion object {
        const val FULFILLMENT_SYNC_FAILED_TAG = "⚠️ Fulfillment Sync Failed"
        const val SHIPPING_COST_NEEDED_TAG = "Faire: Shipping Cost Needed"
    }

    fun recalculateTag(brandOrderMatchId: Id<DbFaireBrandOrderMatch>) {
        val decision = transactor.callPrimaryReadOnly { session ->
            val dbOrderMatch = FaireBrandOrderMatchQueries.findByIdOrNull(session, brandOrderMatchId)
                ?: return@callPrimaryReadOnly null
            val dbPosOrder = dbOrderMatch.pos_order ?: return@callPrimaryReadOnly null
            val dbSyncStatus = BrandOrderFulfillmentSyncStatusQueries
                .singleOrNullByBrandOrderMatchId(session, brandOrderMatchId)
            val shippingCostSyncEnabled = settings.get(
                dbOrderMatch.brand_link.faire_brand.token,
                ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014,
            )
            val tags = BrandOrderFulfillmentSyncTagResolver.resolve(
                shippingCostSyncEnabled = shippingCostSyncEnabled,
                state = dbOrderMatch.brand_order.state,
                shopifyOrderCanceled = dbPosOrder.cancelledAt != null,
                status = dbSyncStatus?.fulfillmentSyncStatus,
                skipReason = dbSyncStatus?.fulfillmentSyncSkipReason,
                hasShipments = dbOrderMatch.brand_order.getShipments(includeDeleted = false).isNotEmpty(),
            ) ?: return@callPrimaryReadOnly null

            ShopifySyncJobValidationHelper.validateBrandLinkFromBrandLinkToken(session, dbOrderMatch.brand_link.token)

            val dbPosLink = dbOrderMatch.brand_link.pos_link
            val posCredentials = dbPosLink.credentialsOrNull()
            if (posCredentials == null) {
                logger.warn(
                    message = "No POS credentials for brand order match, skipping tag recalculation",
                    metadata = mapOf("brandOrderMatchId" to brandOrderMatchId),
                )
                return@callPrimaryReadOnly null
            }

            TagDecision(
                posCredentials = posCredentials,
                orderExternalId = dbPosOrder.external_id,
                shouldAdd = tags.syncFailed,
                needsShippingCost = tags.shippingCostNeeded,
                shippingCostSyncEnabled = shippingCostSyncEnabled,
            )
        } ?: return

        if (decision.shouldAdd) {
            shopifyGraphQLOrderTaggingClient.addTag(decision.posCredentials, decision.orderExternalId, FULFILLMENT_SYNC_FAILED_TAG)
        } else {
            shopifyGraphQLOrderTaggingClient.removeTag(decision.posCredentials, decision.orderExternalId, FULFILLMENT_SYNC_FAILED_TAG)
        }
        if (decision.shippingCostSyncEnabled) {
            if (decision.needsShippingCost) {
                shopifyGraphQLOrderTaggingClient.addTag(decision.posCredentials, decision.orderExternalId, SHIPPING_COST_NEEDED_TAG)
            } else {
                shopifyGraphQLOrderTaggingClient.removeTag(decision.posCredentials, decision.orderExternalId, SHIPPING_COST_NEEDED_TAG)
            }
        }
    }

    private data class TagDecision(
        val posCredentials: PosCredentials,
        val orderExternalId: String,
        val shouldAdd: Boolean,
        val needsShippingCost: Boolean,
        val shippingCostSyncEnabled: Boolean,
    )
}
