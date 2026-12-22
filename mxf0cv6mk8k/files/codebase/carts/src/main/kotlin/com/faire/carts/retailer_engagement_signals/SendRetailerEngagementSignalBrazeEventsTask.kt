package com.faire.carts.retailer_engagement_signals

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RETAILER_MARKETING)
internal class SendRetailerEngagementSignalBrazeEventsTask @Inject constructor(
    private val retailerEngagementSignalService: RetailerEngagementSignalService,
) : Task {
    override fun doWork() {
        retailerEngagementSignalService.enqueueBrazeEvents()
    }
}
