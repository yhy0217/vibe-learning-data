package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.shop_integration.syncpos.common.persistence.DbPosOrder
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class PushSingleFaireBrandOrderFulfillmentJob(
    override val identifierToken: Token<RETAILER_POS_BRAND_LINK>,
    val posOrderId: Id<DbPosOrder>,
) : TokenContextJob<RETAILER_POS_BRAND_LINK>

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)
@Singleton
internal class PushSingleFaireBrandOrderFulfillmentJobHandler @Inject internal constructor(
    private val faireBrandOrderFulfillmentPushService: FaireBrandOrderFulfillmentPushService,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, PushSingleFaireBrandOrderFulfillmentJob>() {
    override fun handleInTokenScope(job: PushSingleFaireBrandOrderFulfillmentJob): JobRun {
        return when (val result = faireBrandOrderFulfillmentPushService.updateFulfillments(job.posOrderId)) {
            is FaireBrandOrderFulfillmentPushService.UpdateFulfillmentsResult.Skip -> {
                JobRun.skip(result.message)
            }
            is FaireBrandOrderFulfillmentPushService.UpdateFulfillmentsResult.Success -> {
                JobRun.done()
            }
            is FaireBrandOrderFulfillmentPushService.UpdateFulfillmentsResult.Error -> {
                val errorMessage =
                    "Failed to update shipments from Shopify fulfillments for brand order ${result.brandOrderToken} on Faire."
                JobRun.abort(errorMessage)
            }
        }
    }
}
