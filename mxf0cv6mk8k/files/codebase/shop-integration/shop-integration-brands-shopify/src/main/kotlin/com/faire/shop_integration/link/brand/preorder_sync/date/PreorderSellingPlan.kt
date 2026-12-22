package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifySellingPlanFulfillmentTrigger
import java.time.Instant

internal data class PreorderSellingPlan(
    val name: String,
    val fulfillmentTrigger: ShopifySellingPlanFulfillmentTrigger?,
    val fulfillmentExactTime: Instant?,
)
