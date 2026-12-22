package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductUpdatesPushService.UpdateProductResult

/**
 * Decides whether a failed image push should quietly skip the job run or abort it loudly.
 *
 * Skips stay observable without a dedicated metric: the job queue already counts every resolution in
 * `faire.message.handler.hits`, labeled by queue and `job_run.state`, and the consumer logs the returned
 * message, which names the failure reason.
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal object ImageSyncFailureResolver {
    fun resolve(
        faireProductToken: Token<PRODUCT>,
        error: UpdateProductResult.Error,
    ): JobRun {
        val failure = error.exception.failure
        if (!failure.isSkippableImageSyncFailure) {
            return JobRun.abort(error.message)
        }

        return JobRun.skip(
            "Skipping image sync for product $faireProductToken due to non-retryable failure " +
                "(${failure.reason}): ${error.message}",
        )
    }
}

/**
 * Whether the product itself is what catalogs rejected, so re-running the job cannot help.
 *
 * Upstream Shopify change events keep re-enqueuing the job for the same product, so aborting on one of these
 * turns a single bad product into a recurring stream of aborts on the non-critical job failures monitor
 * (FD-356773). Anything else keeps aborting on purpose: `UNAUTHORIZED` / `INSUFFICIENT_PERMISSION` signal a
 * broken brand link, `VERSION_MISMATCH` a lost write, and a malformed request a defect in how we build the
 * update — all of which need to stay loud.
 */
private val ApiFailure.isSkippableImageSyncFailure: Boolean
    get() = when (reason) {
        ApiFailureReason.UNPROCESSABLE_ENTITY,
        ApiFailureReason.NOT_FOUND,
        -> true
        ApiFailureReason.BAD_REQUEST -> isProductRejection
        else -> false
    }
