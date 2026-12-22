package com.faire.catalogs.product_listing_quality.real_time_recommendation.images

import com.faire.catalogs.persistence.product_listing_quality.queries.ProductListingQualityRecommendationQueries
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.product_listing_quality.ListingQualityRecommendationSourceOfTruthChecker
import com.faire.catalogs.product_listing_quality.service.BrandProductTokenPaginator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ImageUpdater
import com.faire.persistence.Transactor
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource.REAL_TIME
import com.faire.product_listing_quality.toTagKey
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.HERO_IMAGE_AUTO_CROP
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendationHeroImageReview.AutoCropType.AUTO_CROP_1_1
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendationHeroImageReview.AutoCropType.AUTO_CROP_3_4
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)

@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class RemoveAutoCropsForBrandJobHandler @Inject constructor(
    private val sourceOfTruthChecker: ListingQualityRecommendationSourceOfTruthChecker,
    private val transactor: Transactor,
    private val productFetcher: CatalogProductFetcher,
    private val imageUpdater: ImageUpdater,
    private val brandProductTokenPaginator: BrandProductTokenPaginator,
) : JobHandler<RemoveAutoCropsForBrandJob> {
    override fun handle(job: RemoveAutoCropsForBrandJob): JobRun {
        val brandToken = job.brandToken

        if (!sourceOfTruthChecker.isSourceOfTruth(
                brandToken = brandToken,
                recommendationType = HERO_IMAGE_AUTO_CROP,
                recommendationCreationSource = REAL_TIME,
            )
        ) {
            return JobRun.skip("Skipping job. Not source of truth for auto-crops for brand $brandToken")
        }

        logger.info("Beginning to remove auto crop image tags and delete relevant recommendations for brand $brandToken")

        brandProductTokenPaginator.forEachProductToken(brandToken) { productToken ->
            logger.info(
                "Beginning to remove auto crop image tags and delete relevant recommendations for product $productToken",
            )

            removeAutoCropTagsForProduct(productToken, brandToken)
            revertAutoCropRecommendationsForProduct(productToken, brandToken)
        }

        return JobRun.done()
    }

    private fun removeAutoCropTagsForProduct(productToken: Token<PRODUCT>, brandToken: Token<BRAND>) {
        transactor.callPrimary { session ->
            val dbProduct = productFetcher.findByTokenOrNull(session, productToken) ?: return@callPrimary
            val images = dbProduct.getAllProductAndOptionImages()

            for (image in images) {
                val originalTags = image.tags
                val filteredTags = originalTags.filterNot { tag ->
                    tag.startsWith("${AUTO_CROP_1_1.toTagKey()}:") ||
                        tag.startsWith("${AUTO_CROP_3_4.toTagKey()}:")
                }.toSet()

                if (filteredTags != originalTags) {
                    imageUpdater.setTags(session, image, filteredTags)
                    logger.info("Removed auto-crop tags from image ${image.token} of $productToken from $brandToken")
                }
            }
        }
    }

    private fun revertAutoCropRecommendationsForProduct(productToken: Token<PRODUCT>, brandToken: Token<BRAND>) {
        transactor.callPrimary { session ->
            val dbRecommendations = ProductListingQualityRecommendationQueries.findAppliedAutoCropByProductToken(
                session = session,
                productToken = productToken,
            )

            for (dbRecommendation in dbRecommendations) {
                dbRecommendation.revert()
                session.update(dbRecommendation)
                logger.info(
                    "Reverted auto-crop recommendation ${dbRecommendation.token} for product $productToken from $brandToken",
                )
            }
        }
    }
}
