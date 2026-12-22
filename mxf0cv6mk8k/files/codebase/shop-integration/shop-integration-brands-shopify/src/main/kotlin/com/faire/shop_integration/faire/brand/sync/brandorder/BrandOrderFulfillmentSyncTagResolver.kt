package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.retailers.internal_service.ShopifyFulfillmentSyncSkipReason
import com.faire.shop_integration.faire.brand.FaireBrandOrderExternalState
import com.faire.shop_integration.faire.brand.order_match.DbBrandOrderFulfillmentSyncStatus.FulfillmentSyncStatus

internal object BrandOrderFulfillmentSyncTagResolver {
    fun resolve(
        shippingCostSyncEnabled: Boolean,
        state: FaireBrandOrderExternalState,
        shopifyOrderCanceled: Boolean,
        status: FulfillmentSyncStatus?,
        skipReason: ShopifyFulfillmentSyncSkipReason?,
        hasShipments: Boolean,
    ): Decision? {
        if (!shippingCostSyncEnabled) {
            if (state == FaireBrandOrderExternalState.DELIVERED || shopifyOrderCanceled) {
                return null
            }
            return Decision(
                syncFailed = status in setOf(FulfillmentSyncStatus.SKIPPED, FulfillmentSyncStatus.ERRORED) && !hasShipments &&
                    skipReason != ShopifyFulfillmentSyncSkipReason.ORDER_ALREADY_SHIPPED,
                shippingCostNeeded = false,
            )
        }
        if (shopifyOrderCanceled) {
            return Decision(syncFailed = false, shippingCostNeeded = false)
        }
        if (skipReason == ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED) {
            return Decision(syncFailed = false, shippingCostNeeded = true)
        }
        return Decision(
            syncFailed = status == FulfillmentSyncStatus.ERRORED && !hasShipments &&
                state !in setOf(FaireBrandOrderExternalState.CANCELED, FaireBrandOrderExternalState.DELIVERED),
            shippingCostNeeded = false,
        )
    }

    data class Decision(
        val syncFailed: Boolean,
        val shippingCostNeeded: Boolean,
    )
}
