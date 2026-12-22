package com.faire.carts.retailer_engagement_signals

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class SendRetailerEngagementSignalBrazeEventsJob(
    val retailerToken: Token<RETAILER>,
    val candidates: List<RetailerEngagementSignalCandidate> = listOf(),
) : MqJob

@Singleton
@TagProductArea(ProductArea.RETAILER_MARKETING)
internal class SendRetailerEngagementSignalBrazeEventsJobHandler @Inject constructor(
    private val retailerEngagementSignalService: RetailerEngagementSignalService,
) : JobHandler<SendRetailerEngagementSignalBrazeEventsJob> {
    override fun handle(job: SendRetailerEngagementSignalBrazeEventsJob): JobRun {
        retailerEngagementSignalService.sendBrazeEventsForRetailer(job.retailerToken)
        return JobRun.done()
    }
}
