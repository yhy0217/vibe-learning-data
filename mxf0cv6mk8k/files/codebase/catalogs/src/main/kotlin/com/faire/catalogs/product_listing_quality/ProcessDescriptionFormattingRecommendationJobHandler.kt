package com.faire.catalogs.product_listing_quality

import com.faire.api.common.toValidatedToken
import com.faire.catalogs.product_listing_quality.service.CatalogsDescriptionFormattingRecommendationCreator
import com.faire.catalogs.product_listing_quality.service.CatalogsDescriptionFormattingRecommendationCreator.CreationResult.Skip
import com.faire.catalogs.product_listing_quality.service.CatalogsDescriptionFormattingRecommendationCreator.CreationResult.Success
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.annotations.DataSciencePublishedJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Job to process a new description formatting recommendation from Data Science.
 * These recommendations contain AI-formatted descriptions to be shown to retailers
 * as part of the description formatting experiment.
 */
@DataSciencePublishedJob
internal data class ProcessDescriptionFormattingRecommendationJob(
    val productToken: String,
    val formattedDescription: String,
    val originalDescription: String,
    val shouldApplyRecommendation: Boolean = false,
) : MqJob

@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class ProcessDescriptionFormattingRecommendationJobHandler @Inject internal constructor(
    private val descriptionFormattingRecommendationCreator: CatalogsDescriptionFormattingRecommendationCreator,
) : JobHandler<ProcessDescriptionFormattingRecommendationJob> {

    override fun handle(job: ProcessDescriptionFormattingRecommendationJob): JobRun {
        val productToken = job.productToken.toValidatedToken<PRODUCT>()

        val result = descriptionFormattingRecommendationCreator.createRecommendation(
            productToken = productToken,
            formattedDescription = job.formattedDescription,
            originalDescription = job.originalDescription,
            shouldApplyRecommendation = job.shouldApplyRecommendation,
        )

        return when (result) {
            is Success -> {
                JobRun.done()
            }
            is Skip -> {
                JobRun.skip(result.reason)
            }
        }
    }
}
