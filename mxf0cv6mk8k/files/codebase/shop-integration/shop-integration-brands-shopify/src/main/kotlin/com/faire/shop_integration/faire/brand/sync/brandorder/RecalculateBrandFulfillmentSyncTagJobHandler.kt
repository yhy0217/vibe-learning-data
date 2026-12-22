package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration
import kotlin.time.Duration.Companion.minutes

private val RECALCULATE_TAG_LOCK_DURATION = 10.minutes
private val RECALCULATE_TAG_RETRY_DELAY = Duration.ofSeconds(5)

internal data class RecalculateBrandFulfillmentSyncTagJob(
    override val identifierToken: Token<RETAILER_POS_BRAND_LINK>,
    val brandOrderMatchId: Id<DbFaireBrandOrderMatch>,
) : TokenContextJob<RETAILER_POS_BRAND_LINK>

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)
internal class RecalculateBrandFulfillmentSyncTagJobHandler @Inject internal constructor(
    private val brandOrderFulfillmentSyncTagService: BrandOrderFulfillmentSyncTagService,
    private val jobLocker: JobLocker,
    private val jobPublisher: JobPublisher,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, RecalculateBrandFulfillmentSyncTagJob>() {
    override fun handleInTokenScope(job: RecalculateBrandFulfillmentSyncTagJob): JobRun {
        val result = jobLocker.getLockAndDoWork(
            lockName = "${RecalculateBrandFulfillmentSyncTagJob::class.java.simpleName}::${job.brandOrderMatchId}",
            lockDuration = RECALCULATE_TAG_LOCK_DURATION,
            // Skip contention because the lock holder recalculates the same order.
            handleNotAcquired = { JobRun.done() },
        ) {
            brandOrderFulfillmentSyncTagService.recalculateTag(job.brandOrderMatchId)
            JobRun.done()
        }
        return if (result.state == RunState.ABORTED) requeue(job) else result
    }

    private fun requeue(job: RecalculateBrandFulfillmentSyncTagJob): JobRun {
        jobPublisher.publish(job, RECALCULATE_TAG_RETRY_DELAY)
        return JobRun.done()
    }
}
