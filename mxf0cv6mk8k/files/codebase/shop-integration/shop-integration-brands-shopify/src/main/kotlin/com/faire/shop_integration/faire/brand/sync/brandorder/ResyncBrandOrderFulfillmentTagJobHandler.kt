package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.common.OperationalDoc
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration
import kotlin.time.Duration.Companion.minutes

private val LOCK_DURATION = 1.minutes
private val LOCK_CONTENDED_RETRY_DELAY = Duration.ofSeconds(5)

@OperationalDoc(
    purpose = """
        Updates the fulfillment-source tag on a brand's existing Shopify order after the Faire brand order switches
        between brand fulfillment and Fulfilled by Faire, so the brand's Shopify fulfillment workflows (for example
        POS or 3PL routing keyed on the tag) see who is shipping the order.
    """,
    failureImpact = """
        The job is retried by the queue. While it keeps failing, the Shopify order keeps the old tag, so the brand
        could try to ship an order Faire's warehouse is fulfilling, or the reverse. Faire order data is not changed
        and brands see no error.
    """,
)
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ResyncBrandOrderFulfillmentTagJobHandler @Inject internal constructor(
    private val brandOrderFulfillmentTagResyncer: BrandOrderFulfillmentTagResyncer,
    private val jobLocker: JobLocker,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, ResyncBrandOrderFulfillmentTagJob>() {
    override fun handleInTokenScope(job: ResyncBrandOrderFulfillmentTagJob): JobRun =
        // Per-match lock so two jobs for the same order (e.g. two quick flips) cannot interleave their Shopify calls
        // and leave a stale tag.
        jobLocker.getLockAndDoWork(
            lockName = job.lockName,
            lockDuration = LOCK_DURATION,
            // Retry rather than skip: the job holding the lock may have read fulfilledBy before the latest flip.
            handleNotAcquired = { reason -> JobRun.tryLater(reason, duration = LOCK_CONTENDED_RETRY_DELAY) },
        ) {
            brandOrderFulfillmentTagResyncer.resyncTag(job.brandOrderMatchId, job.brandToken)
            JobRun.done()
        }
}
