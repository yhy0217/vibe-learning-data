package com.faire.catalogs.product_listing_quality.real_time_recommendation

import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationGenerationOutcome
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRequiresOptInForTest
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LQ_CONTENT_GENERATION
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@JobRequiresOptInForTest(LQ_CONTENT_GENERATION)
internal class DescriptionRecommendationJob(
    val productToken: Token<PRODUCT>,
) : MqJob

@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class DescriptionRecommendationJobHandler @Inject internal constructor(
    private val descriptionRecommendationService: DescriptionRecommendationService,
) : JobHandler<DescriptionRecommendationJob> {
    override fun handle(job: DescriptionRecommendationJob): JobRun {
        return when (val result = descriptionRecommendationService.generatedRecommendation(job.productToken)) {
            is DescriptionRecommendationGenerationOutcome.CONCURRENCY_CONFLICT ->
                // If another job handler is generating a description for this product, we likely don't need to run again.
                // But as a fail-safe, we try later anyway.
                JobRun.tryLater(
                    message = "Failed to acquire lock for product ${job.productToken}",
                    duration = Duration.ofMinutes(5),
                )
            is DescriptionRecommendationGenerationOutcome.INELIGIBLE ->
                JobRun.skip("Product is not eligible for a description recommendation ${result.reason}")
            is DescriptionRecommendationGenerationOutcome.ERROR ->
                JobRun.retry("Error while generating description recommendation ${result.error}")
            is DescriptionRecommendationGenerationOutcome.APPLIED ->
                JobRun.done()
            is DescriptionRecommendationGenerationOutcome.GENERATED ->
                JobRun.done()
            is DescriptionRecommendationGenerationOutcome.NOT_FOUND ->
                JobRun.tryLater(
                    message = "Product not found - likely replication delay of ${result.productToken}",
                    // The product queue pages if the replication delay hits 10 minutes, so by setting this to 5,
                    // we should find the product on the second retry at the latest (when there's no incident).
                    duration = Duration.ofMinutes(5),
                )
            is DescriptionRecommendationGenerationOutcome.MISSING_TAXONOMY_TYPE ->
                JobRun.tryLater(
                    message = "Taxonomy type not yet assigned for product ${result.productToken}",
                    duration = Duration.ofMinutes(5),
                )
        }
    }
}
