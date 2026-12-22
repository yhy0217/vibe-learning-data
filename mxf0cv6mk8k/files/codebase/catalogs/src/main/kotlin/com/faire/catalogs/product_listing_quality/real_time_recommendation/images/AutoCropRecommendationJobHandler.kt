package com.faire.catalogs.product_listing_quality.real_time_recommendation.images

import com.faire.api.TooManyRequestsException
import com.faire.catalogs.product_listing_quality.ListingQualityRecommendationSourceOfTruthChecker
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.images.AutoCropRecommendationGenerationOutcome.CONCURRENCY_CONFLICT
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.images.AutoCropRecommendationGenerationOutcome.ERROR
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.images.AutoCropRecommendationGenerationOutcome.GENERATED
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.images.AutoCropRecommendationGenerationOutcome.INELIGIBLE
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.images.AutoCropRecommendationGenerationOutcome.PRODUCT_NOT_FOUND
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.images.AutoCropRecommendationGenerationOutcome.UNABLE_TO_GENERATE_CROPS
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.images.ImageRecommendationService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.env.ServiceName
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.OwningBrandCache
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource.REAL_TIME
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.HERO_IMAGE_AUTO_CROP
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration
import kotlin.random.Random

// When Google Vision rate-limits us, back off for a long, jittered window. The job's SQS retry budget (maxAttempts) is
// limited, so each retry needs to wait long enough to ride out the Google quota window, and the jitter de-correlates the
// retry wave across the many jobs that hit the limit simultaneously.
private val RATE_LIMIT_BACKOFF_BASE: Duration = Duration.ofMinutes(10)
private val RATE_LIMIT_BACKOFF_MAX_JITTER: Duration = Duration.ofMinutes(5)

internal class AutoCropRecommendationJob(
    val productToken: Token<PRODUCT>,
) : MqJob

@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class AutoCropRecommendationJobHandler @Inject internal constructor(
    private val imageRecommendationService: ImageRecommendationService,
    private val owningBrandCache: OwningBrandCache,
    private val listingQualityRecommendationSourceOfTruthChecker: ListingQualityRecommendationSourceOfTruthChecker,
    private val serviceName: ServiceName,
) : JobHandler<AutoCropRecommendationJob> {
    override fun handle(job: AutoCropRecommendationJob): JobRun {
        val owningBrandToken = owningBrandCache.getOwningBrand(job.productToken)
        if (!listingQualityRecommendationSourceOfTruthChecker.isSourceOfTruth(
                brandToken = owningBrandToken,
                recommendationType = HERO_IMAGE_AUTO_CROP,
                recommendationCreationSource = REAL_TIME,
            )
        ) {
            return JobRun.skip("Skipping job. ${serviceName.serviceName} is not currently source of truth for auto-crops")
        }

        val result = try {
            imageRecommendationService.generateAutoCropRecommendation(job.productToken)
        } catch (e: TooManyRequestsException) {
            return JobRun.tryLater(
                "Google Vision rate limited while generating auto crop for ${job.productToken}: ${e.message}",
                cause = e,
                duration = rateLimitBackoff(),
            )
        } catch (e: Exception) {
            return JobRun.tryLater(
                "Error generating auto crop recommendation for ${job.productToken}: ${e.message}",
                duration = Duration.ofMinutes(2),
            )
        }
        return when (result) {
            is INELIGIBLE ->
                JobRun.skip("Product is not eligible for auto crop recommendation ${result.reason}")
            is UNABLE_TO_GENERATE_CROPS ->
                JobRun.skip("Unable to generate crops for ${job.productToken}")
            is ERROR ->
                JobRun.retry("Error while generating auto crop recommendation ${result.error}")
            is GENERATED ->
                JobRun.done()
            is CONCURRENCY_CONFLICT ->
                // If another job handler is generating an auto crop for this product, we likely don't need to run again.
                JobRun.skip(message = "Failed to acquire lock for product ${job.productToken}")
            is PRODUCT_NOT_FOUND ->
                // If there is data replication lag, the product may not be found in the backend database yet.
                // So we try again later.
                JobRun.tryLater(
                    message = "Failed to find product ${job.productToken}",
                    duration = Duration.ofMinutes(2),
                )
        }
    }
}

private fun rateLimitBackoff(): Duration =
    RATE_LIMIT_BACKOFF_BASE.plusMillis(Random.nextLong(RATE_LIMIT_BACKOFF_MAX_JITTER.toMillis()))
