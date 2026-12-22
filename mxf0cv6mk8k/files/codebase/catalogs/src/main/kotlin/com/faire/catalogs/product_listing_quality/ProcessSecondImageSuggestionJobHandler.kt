package com.faire.catalogs.product_listing_quality

import com.faire.api.common.toValidatedToken
import com.faire.catalogs.product_listing_quality.jobs.ProcessSecondImageSuggestionJob
import com.faire.catalogs.product_listing_quality.service.SecondImageSuggestionManager
import com.faire.catalogs.product_listing_quality.service.SecondImageSuggestionManager.Outcome
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product_listing_quality.ImageOrderingModelVersion
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Job handler for the SIP image-ordering experiment. Applies the image-ordering tag to the image selected by Data
 * Science so the frontend can surface it in the second PDP image slot.
 *
 * Note:
 * - Jobs are published directly by Data Science to the `process-second-image-suggestion` SQS queue.
 * - Unlike hero-image suggestions, this records nothing: the image tag itself is the experiment record.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
class ProcessSecondImageSuggestionJobHandler @Inject internal constructor(
    private val secondImageSuggestionManager: SecondImageSuggestionManager,
) : JobHandler<ProcessSecondImageSuggestionJob> {
    override fun handle(job: ProcessSecondImageSuggestionJob): JobRun {
        val productToken = job.productToken.toValidatedToken<PRODUCT>()
        val imageToken = job.imageToken.toValidatedToken<IMAGE>()
        val modelVersion = job.modelVersion ?: ImageOrderingModelVersion.SIP_V1

        return when (val outcome = secondImageSuggestionManager.applyTag(productToken, imageToken, modelVersion)) {
            Outcome.Applied -> JobRun.done()
            is Outcome.Skipped -> JobRun.skip(outcome.reason)
        }
    }
}
