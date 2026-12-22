package com.faire.catalogs.product_listing_quality.real_time_recommendation.images

import com.faire.catalogs.product_listing_quality.service.BrandProductTokenPaginator
import com.faire.catalogs.product_listing_quality.service.HeroImageSuggestionsManager
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)

@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class RevertFocusCropsForBrandJobHandler @Inject constructor(
    private val brandProductTokenPaginator: BrandProductTokenPaginator,
    private val heroImageSuggestionsManager: HeroImageSuggestionsManager,
) : JobHandler<RevertFocusCropsForBrandJob> {
    override fun handle(job: RevertFocusCropsForBrandJob): JobRun {
        val brandToken = job.brandToken

        logger.info("Beginning to revert FOCUS crop suggestions for brand $brandToken")

        brandProductTokenPaginator.forEachProductToken(brandToken) { productToken ->
            heroImageSuggestionsManager.revertAllCropSuggestionsForProduct(productToken)
            logger.info("Reverted FOCUS suggestions for product $productToken from brand $brandToken")
        }

        return JobRun.done()
    }
}
