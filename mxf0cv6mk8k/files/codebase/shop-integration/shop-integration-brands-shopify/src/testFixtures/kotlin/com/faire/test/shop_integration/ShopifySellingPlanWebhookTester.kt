package com.faire.test.shop_integration

import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifyWebhookSellingPlanGroupRemoveJob
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifyWebhookSellingPlanGroupRemoveJobHandler
import jakarta.inject.Inject

@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
class ShopifySellingPlanWebhookTester @Inject internal constructor(
    private val sellingPlanGroupRemoveJobHandler: ShopifyWebhookSellingPlanGroupRemoveJobHandler,
) {
    fun handleSellingPlanGroupRemoveForPosLink(job: ShopifyWebhookSellingPlanGroupRemoveJob): JobRun {
        return sellingPlanGroupRemoveJobHandler.handleForPosLink(job)
    }
}
