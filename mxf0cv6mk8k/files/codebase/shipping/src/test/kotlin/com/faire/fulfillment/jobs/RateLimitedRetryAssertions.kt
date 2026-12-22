package com.faire.fulfillment.jobs

import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.service.FulfillmentVendorClientException
import com.faire.shipping.fulfillment.service.RateLimitedRetryScheduler
import org.assertj.core.api.Assertions.assertThat

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal object RateLimitedRetryAssertions {
    fun assertRateLimitedRetry(
        result: JobRun,
        expectedCause: FulfillmentVendorClientException.RateLimited,
    ) {
        with(result) {
            assertThat(retry).isTrue()
            assertThat(minRetryDelaySeconds).isBetween(
                RateLimitedRetryScheduler.MIN_BACKOFF_SECONDS,
                RateLimitedRetryScheduler.MAX_BACKOFF_SECONDS,
            )
            assertThat(cause).isSameAs(expectedCause)
        }
    }
}
