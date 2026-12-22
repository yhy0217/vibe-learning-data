package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderCancelService.CancelBrandOrdersResult
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderCancelService.CancelBrandOrdersResult.Attempt.CancelSingleBrandOrderResult
import com.faire.syncjobs.jobs.SyncJob
import com.faire.syncjobs.jobs.SyncJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class FaireBrandOrderCancellerJob(
    override val identifierToken: Token<BRAND>,
    override val syncAll: Boolean = false, // We do not use this for pushing order cancellations to Faire
) : SyncJob<BRAND>

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
@Singleton
internal class FaireBrandOrderCancellerJobHandler @Inject internal constructor(
    private val faireBrandOrderCancelService: FaireBrandOrderCancelService,
) : SyncJobHandler<BRAND, FaireBrandOrderCancellerJob>(
    syncConfig = FaireBrandOrderCancellerConfig,
) {
    override fun handleSyncJob(job: FaireBrandOrderCancellerJob, lockRefresher: JobLocker.LockRefresher): JobRun {
        return when (val cancelOrdersResult = faireBrandOrderCancelService.cancelBrandOrders()) {
            is CancelBrandOrdersResult.Skip -> JobRun.skip(cancelOrdersResult.message)
            is CancelBrandOrdersResult.Attempt -> {
                val results = cancelOrdersResult.results
                val errorResults = results.filterIsInstance<CancelSingleBrandOrderResult.Error>()
                if (errorResults.isNotEmpty()) {
                    val errorMessage = "Failed to cancel brand orders ${errorResults.map { it.brandOrderToken }} on Faire."
                    return JobRun.abort(errorMessage)
                }
                return JobRun.done()
            }
        }
    }
}
