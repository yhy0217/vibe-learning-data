package com.faire.shipping.fulfillment.service

import com.faire.common.Randoms
import com.faire.core.jobqueue.JobRun
import java.time.Duration

/**
 * Builds a `JobRun.tryLater` for a `RateLimited` or `TemporarilyUnavailable` exception thrown by a fulfillment vendor.
 *
 * Uses a jittered 2-5 minute delay so that SQS redelivery happens after the ShipBob rate-limit
 * window (60s) has cleared, and so concurrent jobs hitting 429 in the same instant don't
 * re-stampede the vendor when they wake.
 */
internal object RateLimitedRetryScheduler {
    internal const val MIN_BACKOFF_SECONDS: Int = 120
    internal const val MAX_BACKOFF_SECONDS: Int = 300

    fun deferRetry(
        cause: FulfillmentVendorClientException,
        randoms: Randoms,
    ): JobRun {
        val seconds = randoms.nextLongBetween(MIN_BACKOFF_SECONDS.toLong(), MAX_BACKOFF_SECONDS + 1L)
        val delay = Duration.ofSeconds(seconds)
        return JobRun.tryLater(
            message = "ShipBob asked us to retry later (${cause::class.simpleName}); deferring ${delay.seconds}s",
            cause = cause,
            duration = delay,
        )
    }
}
