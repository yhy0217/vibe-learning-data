package com.faire.catalogs.product_listing_quality

import com.faire.api.common.toValidatedToken
import com.faire.catalogs.product_listing_quality.service.HeroImageSuggestionsManager
import com.faire.catalogs.product_listing_quality.service.HeroImageSuggestionsManager.CreationResult
import com.faire.common.TokenType.PRODUCT
import com.faire.core.env.ServiceName
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.annotations.DataSciencePublishedJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.OwningBrandCache
import com.faire.product_listing_quality.FastlyImageParams
import com.faire.product_listing_quality.FastlyImageParams.Type.FASTLY_1X1
import com.faire.product_listing_quality.FastlyImageParams.Type.FASTLY_3X4
import com.faire.product_listing_quality.FastlyImageParams.Type.XP_FASTLY_1X1
import com.faire.product_listing_quality.FastlyImageParams.Type.XP_FASTLY_3X4
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource.OFFLINE
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.HERO_IMAGE_SUGGESTION
import jakarta.inject.Inject
import jakarta.inject.Singleton

@DataSciencePublishedJob
data class FastlyTransformationSuggestionJob(
    val productToken: String,
    val imageToken: String,
    val modelVersion: ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion,
    val shouldAutoApplySuggestion: Boolean,
    val params1x1: FastlyImageParams?,
    val params3x4: FastlyImageParams?,
) : MqJob {
    fun buildParamsMap(): Map<FastlyImageParams.Type, FastlyImageParams> =
        buildMap {
            params1x1?.let { params ->
                put(
                    if (shouldAutoApplySuggestion) FASTLY_1X1 else XP_FASTLY_1X1,
                    params.withModelVersion(modelVersion),
                )
            }
            params3x4?.let { params ->
                put(
                    if (shouldAutoApplySuggestion) FASTLY_3X4 else XP_FASTLY_3X4,
                    params.withModelVersion(modelVersion),
                )
            }
        }
}

/**
 * Job handler to process Fastly transformation suggestions for hero images.
 *
 * This handler creates Fastly transformation suggestions based on the provided parameters,
 *
 * Upon the completion of this job:
 * 1. A hero image suggestion entity is created for the specified product and image tokens.
 * 2. one or two fastly tags is created and associated with the hero image.
 *    - When shouldAutoApplySuggestion is not set, the tags will be prefixed with "xp_fastly_1x1" or "xp_fastly_3x4".
 *    - When shouldAutoApplySuggestion is set, the tags will be prefixed with "fastly_1x1" or "fastly_3x4".
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
class FastlyTransformationSuggestionHandler @Inject internal constructor(
    private val heroImageSuggestionsManager: HeroImageSuggestionsManager,
    private val listingQualityRecommendationSourceOfTruthChecker: ListingQualityRecommendationSourceOfTruthChecker,
    private val owningBrandCache: OwningBrandCache,
    private val serviceName: ServiceName,
) : JobHandler<FastlyTransformationSuggestionJob> {
    override fun handle(job: FastlyTransformationSuggestionJob): JobRun {
        val productToken = job.productToken.toValidatedToken<PRODUCT>()
        val owningBrandToken = owningBrandCache.getOwningBrand(productToken)
        if (!listingQualityRecommendationSourceOfTruthChecker.isSourceOfTruth(
                brandToken = owningBrandToken,
                recommendationType = HERO_IMAGE_SUGGESTION,
                recommendationCreationSource = OFFLINE,
            )
        ) {
            return JobRun.skip("Skipping job. ${serviceName.serviceName} is not currently source of truth for focus crops")
        }

        if (job.params1x1 == null && job.params3x4 == null) {
            return JobRun.abort("No Fastly transformation parameters provided; skipping suggestion creation.")
        }
        val result = heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = job.imageToken.toValidatedToken(),
            modelVersion = job.modelVersion,
            params = job.buildParamsMap(),
            shouldAutoApplySuggestion = job.shouldAutoApplySuggestion,
        )
        return when (result) {
            is CreationResult.ABORT -> JobRun.abort(result.message)
            is CreationResult.SUCCESS -> JobRun.done("Fastly transformation suggestion created successfully.")
            is CreationResult.SKIP -> JobRun.skip("Skipping creation of Fastly transformation suggestion: ${result.message}")
        }
    }
}
