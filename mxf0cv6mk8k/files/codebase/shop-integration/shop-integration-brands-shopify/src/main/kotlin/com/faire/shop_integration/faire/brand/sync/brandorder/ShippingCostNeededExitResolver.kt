package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.retailers.internal_service.ShopifyFulfillmentSyncSkipReason
import com.faire.shop_integration.faire.brand.sync.brandorder.metrics.ShippingCostNeededLeftMetric.How

internal object ShippingCostNeededExitResolver {
    fun resolve(
        skipReason: ShopifyFulfillmentSyncSkipReason?,
        hasIncomingTrackingCodes: Boolean,
    ): How {
        return when (skipReason) {
            ShopifyFulfillmentSyncSkipReason.CANCELED -> How.CANCELED
            ShopifyFulfillmentSyncSkipReason.DELIVERED -> How.DELIVERED
            ShopifyFulfillmentSyncSkipReason.PAYMENT_INITIATED -> How.PAYMENT_INITIATED
            null -> if (hasIncomingTrackingCodes) How.RESOLVED_ON_FAIRE else How.OTHER
            ShopifyFulfillmentSyncSkipReason.ORDER_ALREADY_SHIPPED,
            ShopifyFulfillmentSyncSkipReason.SHOPIFY_FULFILLMENT_SYNC_SKIP_REASON_UNKNOWN,
            ShopifyFulfillmentSyncSkipReason.VARIABLE_RATE_NO_COST,
            ShopifyFulfillmentSyncSkipReason.FAIRE_FUNDED_FREE_SHIPPING,
            ShopifyFulfillmentSyncSkipReason.MIXED_FULFILLMENT_METHODS,
            ShopifyFulfillmentSyncSkipReason.CONCURRENT_SYNC_IN_PROGRESS,
            ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED,
            -> How.OTHER
        }
    }
}
