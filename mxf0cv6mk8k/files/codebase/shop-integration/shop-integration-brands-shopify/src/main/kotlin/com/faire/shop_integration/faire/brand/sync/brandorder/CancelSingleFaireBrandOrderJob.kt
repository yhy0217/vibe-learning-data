package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderCancelService.CancelBrandOrdersResult
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderCancelService.CancelBrandOrdersResult.Attempt.CancelSingleBrandOrderResult
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class CancelSingleFaireBrandOrderJob(
    override val identifierToken: Token<RETAILER_POS_BRAND_LINK>,
    val matchId: Id<DbFaireBrandOrderMatch>,
) : TokenContextJob<RETAILER_POS_BRAND_LINK>

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
@Singleton
internal class CancelSingleFaireBrandOrderJobHandler @Inject internal constructor(
    private val faireBrandOrderCancelService: FaireBrandOrderCancelService,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, CancelSingleFaireBrandOrderJob>() {
    override fun handleInTokenScope(job: CancelSingleFaireBrandOrderJob): JobRun {
        return when (val cancelOrdersResult = faireBrandOrderCancelService.cancelBrandOrders(job.matchId)) {
            is CancelBrandOrdersResult.Skip -> JobRun.skip(cancelOrdersResult.message)
            is CancelBrandOrdersResult.Attempt -> {
                return when (val result = cancelOrdersResult.results.single()) {
                    is CancelSingleBrandOrderResult.Error -> {
                        val errorMessage = "Failed to cancel brand order ${result.brandOrderToken} on Faire."
                        JobRun.abort(errorMessage)
                    }
                    is CancelSingleBrandOrderResult.Success -> JobRun.done()
                }
            }
        }
    }
}
