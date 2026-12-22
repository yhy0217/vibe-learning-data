package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PREORDERS)
internal class ShopifySellingPlanRefetchSweepTask @Inject internal constructor(
    private val jobPublisher: JobPublisher,
) : Task {
    override fun doWork() {
        jobPublisher.publish(ShopifySellingPlanRefetchSweepJob())
    }
}
