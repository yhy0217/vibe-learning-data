package com.faire.catalogs.product_listing_quality

import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_listing_quality.jobs.MarkAutoCropRecommendationStaleJob
import com.faire.catalogs.product_listing_quality.service.ProductUpdateRecommendationListener
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.images.ImageRecommendationService
import com.faire.core.env.ServiceName
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.OwningBrandCache
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource.REAL_TIME
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.HERO_IMAGE_AUTO_CROP
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Job handler for marking auto-crop recommendations as stale after a product update.
 *
 * This handler processes jobs published by [ProductUpdateRecommendationListener] when
 * a product's images change. It checks if the recommendation should be marked as stale because:
 * 1. The best (hero) image has changed from what the recommendation was based on
 *
 * This is the catalogs equivalent of what was formerly
 * BackendProductListingQualityRecommendationEditor.maybeMarkAutoCroppedImageRecommendationAsStaleForProduct
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
class MarkAutoCropRecommendationStaleJobHandler @Inject internal constructor(
    private val transactor: Transactor,
    private val listingQualityRecommendationSourceOfTruthChecker: ListingQualityRecommendationSourceOfTruthChecker,
    private val serviceName: ServiceName,
    private val imageRecommendationService: ImageRecommendationService,
    private val owningBrandCache: OwningBrandCache,
) : JobHandler<MarkAutoCropRecommendationStaleJob> {
    override fun handle(job: MarkAutoCropRecommendationStaleJob): JobRun {
        val productToken = job.productToken
        val brandToken = owningBrandCache.getOwningBrand(productToken)

        if (!listingQualityRecommendationSourceOfTruthChecker.isSourceOfTruth(
                brandToken = brandToken,
                recommendationType = HERO_IMAGE_AUTO_CROP,
                recommendationCreationSource = REAL_TIME,
            )
        ) {
            return JobRun.skip(
                "${serviceName.serviceName} is not currently source of truth for auto-crop recommendations",
            )
        }

        return transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)

            val bestImageToken = dbProduct.getBestImage()?.token
                ?: return@callPrimary JobRun.skip("No best image found for product $productToken")

            imageRecommendationService.maybeMarkAutoCropRecommendationsAsStale(
                productToken = productToken,
                newBestImageToken = bestImageToken,
            )

            JobRun.done()
        }
    }
}
