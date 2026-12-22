package com.faire.catalogs.product_listing_quality

import com.faire.api.common.toValidatedToken
import com.faire.catalogs.product_listing_quality.jobs.ProcessNewHeroImageSuggestionJob
import com.faire.catalogs.product_listing_quality.service.HeroImageSuggestionsManager
import com.faire.catalogs.product_listing_quality.service.HeroImageSuggestionsManager.CreationResult.ABORT
import com.faire.catalogs.product_listing_quality.service.HeroImageSuggestionsManager.CreationResult.SKIP
import com.faire.catalogs.product_listing_quality.service.HeroImageSuggestionsManager.CreationResult.SUCCESS
import com.faire.catalogs.product_listing_quality.service.MigratingProductListingQualityRecommendationCreator
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.core.env.ServiceName
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.OwningBrandCache
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource.OFFLINE
import com.faire.product_listing_quality.ProductListingQualityRecommendationState.APPLIED
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.HERO_IMAGE_SUGGESTION
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Job handler for processing new hero image suggestions from the offline job queue.
 *
 * Note:
 * - Currently these jobs are coming from Data Science, they published the suggestions to the SQS queue, and we process
 * them here.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
class ProcessNewHeroImageSuggestionJobHandler @Inject internal constructor(
    private val heroImageSuggestionsManager: HeroImageSuggestionsManager,
    private val migratingRecommendationCreator: MigratingProductListingQualityRecommendationCreator,
    private val listingQualityRecommendationSourceOfTruthChecker: ListingQualityRecommendationSourceOfTruthChecker,
    private val owningBrandCache: OwningBrandCache,
    private val serviceName: ServiceName,
) : JobHandler<ProcessNewHeroImageSuggestionJob> {
    override fun handle(job: ProcessNewHeroImageSuggestionJob): JobRun {
        val productToken = job.productToken.toValidatedToken<PRODUCT>()
        val suggestedHeroImageToken = job.suggestedHeroImageToken.toValidatedToken<IMAGE>()

        val owningBrandToken = owningBrandCache.getOwningBrand(productToken)
        if (!listingQualityRecommendationSourceOfTruthChecker.isSourceOfTruth(
                brandToken = owningBrandToken,
                recommendationType = HERO_IMAGE_SUGGESTION,
                recommendationCreationSource = OFFLINE,
            )
        ) {
            return JobRun.skip("Skipping job. ${serviceName.serviceName} is not currently source of truth for hero image suggestions")
        }

        val result = heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = job.currentHeroImageToken.toValidatedToken<IMAGE>(),
            suggestedImageToken = suggestedHeroImageToken,
            modelVersion = job.modelVersion,
            shouldAutoApplySuggestion = job.shouldAutoApplySuggestion,
        )

        val wasHeroImageReplaced =
            result is SUCCESS && result.replacedImage != null
        if (wasHeroImageReplaced) {
            migratingRecommendationCreator.createForHeroImage(
                productToken = productToken,
                recommendedHeroImageToken = suggestedHeroImageToken,
                replacedHeroImageToken = result.replacedImage,
                recommendationType = HERO_IMAGE_SUGGESTION,
                creationSource = OFFLINE,
                state = APPLIED,
                modelVersion = job.modelVersion,
            )
        }

        return when (result) {
            is ABORT -> JobRun.abort(result.message)
            is SKIP -> JobRun.skip(result.message)
            is SUCCESS -> JobRun.done()
        }
    }
}
