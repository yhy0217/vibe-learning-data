package com.faire.catalogs.product_listing_quality

import com.faire.api.common.toValidatedToken
import com.faire.catalogs.product_listing_quality.jobs.ProcessImageOrderingSuggestionJob
import com.faire.catalogs.product_listing_quality.service.ImageOrderingSuggestionManager
import com.faire.catalogs.product_listing_quality.service.ImageOrderingSuggestionManager.Outcome
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product_listing_quality.ImageOrderingModelVersion
import com.faire.product_listing_quality.ProductListingQualityImageOrderingTag.FOURTH_IMAGE_POSITION
import com.faire.product_listing_quality.ProductListingQualityImageOrderingTag.SECOND_IMAGE_POSITION
import com.faire.product_listing_quality.ProductListingQualityImageOrderingTag.THIRD_IMAGE_POSITION
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Tags the images Data Science suggests for the second, third and fourth PDP image slots. Jobs are published directly
 * by Data Science to the `process-image-ordering-suggestion` SQS queue, and the image tags are the experiment record.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
class ProcessImageOrderingSuggestionJobHandler @Inject internal constructor(
    private val imageOrderingSuggestionManager: ImageOrderingSuggestionManager,
) : JobHandler<ProcessImageOrderingSuggestionJob> {
    override fun handle(job: ProcessImageOrderingSuggestionJob): JobRun {
        val modelVersion = job.modelVersion ?: return JobRun.abort("Missing or unknown model version")
        if (modelVersion != ImageOrderingModelVersion.IMAGE_ORDERING_LIFESTYLE_V1) {
            return JobRun.abort("Model version $modelVersion is not supported")
        }

        val productToken = job.productToken.toValidatedToken<PRODUCT>()
        val imageTokensByPosition = mapOf(
            SECOND_IMAGE_POSITION to job.secondImageToken.toValidatedToken<IMAGE>(),
            THIRD_IMAGE_POSITION to job.thirdImageToken.toValidatedToken<IMAGE>(),
            FOURTH_IMAGE_POSITION to job.fourthImageToken.toValidatedToken<IMAGE>(),
        )

        return when (
            val outcome = imageOrderingSuggestionManager.applyTags(
                productToken = productToken,
                imageTokensByPosition = imageTokensByPosition,
                modelVersion = modelVersion,
            )
        ) {
            Outcome.Applied -> JobRun.done()
            is Outcome.Skipped -> JobRun.skip(outcome.reason)
        }
    }
}
