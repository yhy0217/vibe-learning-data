package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.common.mapNotNullToSet
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.retailers.internal_service.ShopifyFulfillmentSyncSkipReason
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.faire.brand.FaireBrandOrderExternalState
import com.faire.shop_integration.faire.brand.order_match.BrandOrderFulfillmentSyncStatusQueries
import com.faire.shop_integration.faire.brand.order_match.DbBrandOrderFulfillmentSyncStatus.FulfillmentSyncStatus
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandOrderShippingCostLifecycleService @Inject internal constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val shippingCostMetrics: BrandOrderShippingCostMetrics,
) {
    fun reconcile(brandOrderMatchId: Id<DbFaireBrandOrderMatch>): Boolean {
        return transactor.callPrimary { session ->
            val dbMatch = FaireBrandOrderMatchQueries.findByIdOrNull(session, brandOrderMatchId)
                ?: return@callPrimary false
            val dbFulfillmentStatus = BrandOrderFulfillmentSyncStatusQueries.singleOrNullByBrandOrderMatchId(session, dbMatch.id)
                ?: return@callPrimary false
            if (dbFulfillmentStatus.fulfillmentSyncSkipReason != ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED ||
                !settings.get(dbMatch.brand_link.faire_brand.token, ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014)
            ) {
                return@callPrimary false
            }
            val blockedReason = when (dbMatch.brand_order.state) {
                FaireBrandOrderExternalState.CANCELED -> ShopifyFulfillmentSyncSkipReason.CANCELED
                FaireBrandOrderExternalState.DELIVERED -> ShopifyFulfillmentSyncSkipReason.DELIVERED
                FaireBrandOrderExternalState.NEW,
                FaireBrandOrderExternalState.PROCESSING,
                FaireBrandOrderExternalState.PRE_TRANSIT,
                FaireBrandOrderExternalState.IN_TRANSIT,
                FaireBrandOrderExternalState.BACKORDERED,
                -> null
            }
            val existingCodes = dbMatch.brand_order.getShipments(includeDeleted = false).mapNotNullToSet { dbShipment ->
                dbShipment.trackingCode?.let(PosOrderShipmentResolver::normalizeTrackingCode)
            }
            val incomingCodes = dbMatch.pos_order?.let { PosOrderShipmentResolver.incomingShipments(session, it) }
                .orEmpty().mapNotNullToSet { it.trackingCode?.let(PosOrderShipmentResolver::normalizeTrackingCode) }
            if (blockedReason == null && incomingCodes.any { it !in existingCodes }) {
                return@callPrimary false
            }
            dbFulfillmentStatus.fulfillmentSyncStatus = if (blockedReason != null || incomingCodes.isEmpty()) {
                FulfillmentSyncStatus.SKIPPED
            } else {
                FulfillmentSyncStatus.MANUAL_RESOLVED
            }
            dbFulfillmentStatus.fulfillmentSyncSkipReason = blockedReason ?: if (incomingCodes.isEmpty()) {
                ShopifyFulfillmentSyncSkipReason.SHOPIFY_FULFILLMENT_SYNC_SKIP_REASON_UNKNOWN
            } else {
                null
            }
            session.update(dbFulfillmentStatus)
            shippingCostMetrics.recordTransition(
                session = session,
                dbMatch = dbMatch,
                previouslyNeeded = true,
                currentlyNeeded = false,
                how = ShippingCostNeededExitResolver.resolve(blockedReason, incomingCodes.isNotEmpty()),
            )
            true
        }
    }
}
