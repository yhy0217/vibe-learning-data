package com.faire.catalogs.product_listing_quality.service.real_time_recommendation.images

import com.faire.catalogs.persistence.product_listing_quality.queries.ListingQualityBrandFeatureExclusionQueries
import com.faire.catalogs.persistence.product_listing_quality.queries.ListingQualityCategoryTreeNodeQueries
import com.faire.catalogs.persistence.product_listing_quality.queries.ProductListingQualityRecommendationQueries
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.product_listing_quality.service.MigratingProductListingQualityRecommendationCreator
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.images.AutoCropRecommendationGenerationOutcome.CONCURRENCY_CONFLICT
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.images.AutoCropRecommendationGenerationOutcome.ERROR
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.images.AutoCropRecommendationGenerationOutcome.GENERATED
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.images.AutoCropRecommendationGenerationOutcome.INELIGIBLE
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.images.AutoCropRecommendationGenerationOutcome.PRODUCT_NOT_FOUND
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.images.AutoCropRecommendationGenerationOutcome.UNABLE_TO_GENERATE_CROPS
import com.faire.cluster.lock.GlobalLock
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.image_crop.InternalImageCropClient
import com.faire.persistence.Transactor
import com.faire.product_listing_quality.IssueDetectionRules
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource.REAL_TIME
import com.faire.product_listing_quality.ProductListingQualityRecommendationState.APPLIED
import com.faire.proto.data.Image
import com.faire.proto.product_listing_quality.BrandFeatureExclusionType.REAL_TIME_AUTO_CROP_RECOMMENDATIONS
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.HERO_IMAGE_AUTO_CROP
import com.faire.retailers.internal_service.InternalGenerateAutoCropImageRequest
import com.faire.settings.CoreProductListingQualitySettings.AUTO_CROP_RECOMMENDATION_EXCLUDED_CATEGORY_PATH_IDENTIFIERS
import com.faire.settings.CoreProductListingQualitySettings.AUTO_CROP_RECOMMENDATION_EXCLUDED_TAXONOMY_TYPE_TOKENS
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.time.Duration.Companion.minutes

/**
 * Service for providing real time image issue corrections.
 */
@Singleton
class ImageRecommendationService @Inject internal constructor(
    private val migratingRecommendationCreator: MigratingProductListingQualityRecommendationCreator,
    private val globalLock: GlobalLock,
    private val productFetcher: CatalogProductFetcher,
    private val transactor: Transactor,
    private val settings: Settings,
    private val wireAdapter: WireAdapter,
    private val internalImageCropClient: InternalImageCropClient,
) {
    fun generateAutoCropRecommendation(
        productToken: Token<PRODUCT>,
    ): AutoCropRecommendationGenerationOutcome {
        val (brandToken, productImages) = getBrandTokenAndProductImages(productToken)
            ?: return PRODUCT_NOT_FOUND

        if (isExcludedTaxonomyType(productToken)) {
            return INELIGIBLE(reason = "Product $productToken is excluded due to taxonomy type.")
        }

        if (isProductExcludedFromAutoCropByLinkedCategory(productToken)) {
            return INELIGIBLE(reason = "Product $productToken is excluded due to a linked category.")
        }

        // Check if the brand is excluded from the feature
        if (isBrandExcluded(brandToken)) {
            return INELIGIBLE(reason = "Brand $brandToken with $productToken is excluded from auto crop recommendations.")
        }

        // Get the image to auto crop
        val imageToken = AutoCropProductImageSelector.selectSourceImage(productImages)?.token
            ?: return ERROR(error = "No best image found for product $productToken.")

        // Check if we have an existing auto crop recommendation for this product + image
        if (hasExistingRecommendation(productToken, imageToken.toToken())) {
            return INELIGIBLE(reason = "Recommendation already exists for product $productToken")
        }

        // Check if image has cropping issue
        val hasCroppingIssue = IssueDetectionRules.isEligibleForAutoCrop(
            images = productImages,
            isApparelBrand = null, // TODO(FD-291353): setting this to null means we always check for a square ratio. Why?
        )

        // If there is no cropping issue, the product is ineligible for auto crop recommendation
        if (!hasCroppingIssue) {
            return INELIGIBLE(reason = "No cropping issue detected for product $productToken.")
        }

        // Generate auto-cropped image
        val autoCroppedImage = generateAutoCrop(
            imageToken = imageToken.toToken(),
            brandToken = brandToken,
        ) ?: return UNABLE_TO_GENERATE_CROPS

        // Acquire lock for creating and applying recommendation in DB
        var outcome: AutoCropRecommendationGenerationOutcome = CONCURRENCY_CONFLICT
        globalLock.tryRunWithLock(
            lockName = "generate-auto-crop-recommendation-$productToken",
            // We expect the generation to usually run within 30 seconds. Let's give it 5 minutes to be safe.
            lockDurationMillis = 5.minutes.inWholeMilliseconds,
        ) {
            // Create the recommendation in the DB
            val createdRecommendation = migratingRecommendationCreator.createForHeroImage(
                productToken = productToken,
                recommendedHeroImageToken = autoCroppedImage.token!!.toToken(),
                replacedHeroImageToken = imageToken.toToken(),
                recommendationType = HERO_IMAGE_AUTO_CROP,
                creationSource = REAL_TIME,
                state = APPLIED,
            ) ?: return@tryRunWithLock ERROR(
                error = "Failed to create recommendation for product $productToken.",
            )
            outcome = GENERATED(
                recommendedImage = autoCroppedImage,
                recommendationToken = createdRecommendation.token!!.toToken(),
            )
        }
        return outcome
    }

    /**
     * Marks auto-crop recommendations as stale if the best image has changed.
     *
     * This checks all in-progress auto-crop recommendations for the given product and marks them
     * as stale if the current best image token doesn't match any of the recommendation's image tokens
     * (recommended, override, or replaced).
     *
     * @param productToken The product token to check recommendations for
     * @param newBestImageToken The current best image token for the product
     */
    fun maybeMarkAutoCropRecommendationsAsStale(
        productToken: Token<PRODUCT>,
        newBestImageToken: Token<IMAGE>,
    ) {
        val activeRecommendations = findInProgressAutoCropRecommendations(productToken)

        for (recommendation in activeRecommendations) {
            val imageTokenExistsOnRecommendation = imageTokenExistsOnRecommendation(
                recommendedImageToken = recommendation.recommendedImageToken,
                overrideImageToken = recommendation.overrideImageToken,
                replacedImageToken = recommendation.replacedImageToken,
                newBestImageToken = newBestImageToken,
            )

            if (!imageTokenExistsOnRecommendation) {
                markRecommendationAsStale(recommendation.recommendationToken)
            }
        }
    }

    private fun getBrandTokenAndProductImages(productToken: Token<PRODUCT>): Pair<Token<BRAND>, List<Image>>? {
        return transactor.callReplicaReadOnly { session ->
            val dbProduct = productFetcher.findByTokenOrNull(session, productToken)
                ?: return@callReplicaReadOnly null
            Pair(dbProduct.brandToken, dbProduct.getWiredSortedImages(wireAdapter))
        }
    }

    private fun isExcludedTaxonomyType(productToken: Token<PRODUCT>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            val taxonomyTypeToken = productFetcher.findByToken(session, productToken).taxonomyTypeToken
            taxonomyTypeToken in settings.get(AUTO_CROP_RECOMMENDATION_EXCLUDED_TAXONOMY_TYPE_TOKENS)
        }
    }

    /**
     * A product is excluded if any of its category path identifiers is a descendant of, or exactly
     * matches, a "linked" ancestor category path identifier from
     * [AUTO_CROP_RECOMMENDATION_EXCLUDED_CATEGORY_PATH_IDENTIFIERS]. Linking an ancestor category
     * therefore excludes all of its descendant categories as well.
     */
    private fun isProductExcludedFromAutoCropByLinkedCategory(productToken: Token<PRODUCT>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            val productPathIdentifiers = ListingQualityCategoryTreeNodeQueries
                .fetchTreeNodePathIdentifiersByProduct(session, productToken)
            val excludedAncestorPathIdentifiers =
                settings.get(AUTO_CROP_RECOMMENDATION_EXCLUDED_CATEGORY_PATH_IDENTIFIERS)

            AutoCropCategoryExclusionResolver.isExcluded(productPathIdentifiers, excludedAncestorPathIdentifiers)
        }
    }

    private fun isBrandExcluded(brandToken: Token<BRAND>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            ListingQualityBrandFeatureExclusionQueries.exists(
                session = session,
                brandToken = brandToken,
                featureType = REAL_TIME_AUTO_CROP_RECOMMENDATIONS,
            )
        }
    }

    private fun hasExistingRecommendation(productToken: Token<PRODUCT>, imageToken: Token<IMAGE>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            ProductListingQualityRecommendationQueries.hasExistingRecommendationForImage(
                session = session,
                productToken = productToken,
                imageToken = imageToken,
                creationSource = REAL_TIME,
            )
        }
    }

    private fun generateAutoCrop(imageToken: Token<IMAGE>, brandToken: Token<BRAND>): Image? {
        val request = InternalGenerateAutoCropImageRequest(
            imageToken = imageToken.toString(),
            brandToken = brandToken.toString(),
        )
        return internalImageCropClient.generateAutoCrop(request).croppedImage
    }

    private fun findInProgressAutoCropRecommendations(
        productToken: Token<PRODUCT>,
    ): List<AutoCropRecommendationInfo> {
        return transactor.callReplicaReadOnly { session ->
            val recommendations = ProductListingQualityRecommendationQueries
                .findExistingInProgressHeroImageRecommendations(session, productToken)

            recommendations
                .filter { it.recommendationType == HERO_IMAGE_AUTO_CROP }
                .mapNotNull { recommendation ->
                    val heroImageRecommendation = recommendation.heroImageRecommendation ?: return@mapNotNull null
                    AutoCropRecommendationInfo(
                        recommendationToken = recommendation.token,
                        recommendedImageToken = heroImageRecommendation.recommendedImageToken,
                        overrideImageToken = heroImageRecommendation.overrideImageToken,
                        replacedImageToken = heroImageRecommendation.replacedImageToken,
                    )
                }
        }
    }

    private fun markRecommendationAsStale(recommendationToken: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>) {
        transactor.callPrimary { session ->
            val recommendation = ProductListingQualityRecommendationQueries.findByToken(session, recommendationToken)
            recommendation.markStale()
            session.update(recommendation)
        }
    }

    private fun imageTokenExistsOnRecommendation(
        recommendedImageToken: Token<IMAGE>,
        overrideImageToken: Token<IMAGE>?,
        replacedImageToken: Token<IMAGE>?,
        newBestImageToken: Token<IMAGE>,
    ): Boolean {
        return recommendedImageToken == newBestImageToken ||
            overrideImageToken == newBestImageToken ||
            replacedImageToken == newBestImageToken
    }
}

/**
 * Data class containing the relevant information from an auto-crop recommendation
 * needed to determine if it should be marked as stale.
 */
data class AutoCropRecommendationInfo(
    val recommendationToken: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>,
    val recommendedImageToken: Token<IMAGE>,
    val overrideImageToken: Token<IMAGE>?,
    val replacedImageToken: Token<IMAGE>?,
)

sealed interface AutoCropRecommendationGenerationOutcome {
    data class GENERATED(
        val recommendedImage: Image,
        val recommendationToken: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>,
    ) : AutoCropRecommendationGenerationOutcome
    data class INELIGIBLE(val reason: String) : AutoCropRecommendationGenerationOutcome
    data class ERROR(val error: String) : AutoCropRecommendationGenerationOutcome
    data object CONCURRENCY_CONFLICT : AutoCropRecommendationGenerationOutcome
    data object UNABLE_TO_GENERATE_CROPS : AutoCropRecommendationGenerationOutcome
    data object PRODUCT_NOT_FOUND : AutoCropRecommendationGenerationOutcome
}
