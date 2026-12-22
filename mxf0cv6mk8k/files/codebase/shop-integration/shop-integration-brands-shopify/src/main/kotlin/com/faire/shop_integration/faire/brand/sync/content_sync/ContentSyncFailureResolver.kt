package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductUpdatesPushService.UpdateProductResult
import com.squareup.wire.GrpcStatus

/**
 * Decides whether a failed content push should skip the job run or abort it loudly.
 *
 * Aborting unsyncable catalogs 400s is the wrong job state: Shopify re-enqueues the same product
 * and the abort rate trips the content-sync failure monitor (CG-4713). Skip matches lifecycle
 * handling of the same `UpdateProductResult.Error`.
 *
 * Skips stay observable without a dedicated metric: the job queue already counts every resolution in
 * `faire.message.handler.hits`, labeled by queue and `job_run.state`, and the consumer logs the
 * returned message, which names the failure reason.
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal object ContentSyncFailureResolver {
    fun resolve(
        faireProductToken: Token<PRODUCT>,
        error: UpdateProductResult.Error,
    ): JobRun {
        val failure = error.exception.failure
        if (!failure.isSkippableContentSyncFailure) {
            return JobRun.abort(error.message)
        }

        return JobRun.skip(
            "Skipping content sync for product $faireProductToken due to non-retryable failure " +
                "(${failure.reason}): ${error.message}",
        )
    }
}

/**
 * Whether retrying this catalogs failure cannot succeed, so the run should skip rather than abort.
 *
 * `BAD_REQUEST` is skippable when catalogs named a product field / non-INVALID_ARGUMENT status
 * (`isProductRejection`) *or* when it returned the generic INVALID_ARGUMENT "Bad Request" envelope
 * that `GrpcExceptionMapper` uses when ApiError details are stripped. Image sync aborts that
 * envelope on purpose; content sync must skip it — it is the production shape of unsyncable
 * products (no field name, `BAD_REQUEST (400): null`). A specific INVALID_ARGUMENT message
 * without a field name is still a malformed request and stays an abort.
 */
internal val ApiFailure.isSkippableContentSyncFailure: Boolean
    get() = when (reason) {
        ApiFailureReason.UNPROCESSABLE_ENTITY,
        ApiFailureReason.NOT_FOUND,
        -> true
        ApiFailureReason.BAD_REQUEST -> isProductRejection || isCatalogsInvalidArgumentFallback
        else -> false
    }

/**
 * The catalogs gRPC fallback for a 400 with no field name: status INVALID_ARGUMENT and message
 * "Bad Request". `isProductRejection` treats this as a malformed request; for content sync it is
 * the observed production validation envelope and must skip.
 */
private val ApiFailure.isCatalogsInvalidArgumentFallback: Boolean
    get() = serviceErrorCode == GrpcStatus.INVALID_ARGUMENT.name &&
        message.equals("Bad Request", ignoreCase = true)
