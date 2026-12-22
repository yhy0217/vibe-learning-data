package com.faire.catalogs.product_listing_quality

import com.faire.api.common.toValidatedToken
import com.faire.catalogs.persistence.product_listing_quality.queries.ListingQualityHeroImageSuggestionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_listing_quality.jobs.MarkHeroImageSuggestionStaleJob
import com.faire.catalogs.product_listing_quality.service.HeroImageSuggestionsManager
import com.faire.catalogs.product_listing_quality.service.ProductUpdateRecommendationListener
import com.faire.common.TokenType.PRODUCT
import com.faire.core.env.ServiceName
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource.OFFLINE
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.HERO_IMAGE_SUGGESTION
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Job handler for marking hero image suggestions as stale after a product update.
 *
 * This handler processes jobs published by [ProductUpdateRecommendationListener] when
 * a product's images change. It checks if the suggestion should be marked as stale because:
 * 1. The suggested image has been deleted from the product
 * 2. The current hero image has changed from what the suggestion was based on
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
class MarkHeroImageSuggestionStaleJobHandler @Inject internal constructor(
    private val transactor: Transactor,
    private val heroImageSuggestionsManager: HeroImageSuggestionsManager,
    private val listingQualityRecommendationSourceOfTruthChecker: ListingQualityRecommendationSourceOfTruthChecker,
    private val serviceName: ServiceName,
) : JobHandler<MarkHeroImageSuggestionStaleJob> {
    override fun handle(job: MarkHeroImageSuggestionStaleJob): JobRun {
        val productToken = job.productToken.toValidatedToken<PRODUCT>()

        return transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)

            if (!listingQualityRecommendationSourceOfTruthChecker.isSourceOfTruth(
                    brandToken = dbProduct.brandToken,
                    recommendationType = HERO_IMAGE_SUGGESTION,
                    recommendationCreationSource = OFFLINE,
                )
            ) {
                return@callPrimary JobRun.skip(
                    "${serviceName.serviceName} is not currently source of truth for hero image suggestions",
                )
            }

            val dbActiveSuggestions = ListingQualityHeroImageSuggestionQueries.findActiveByProductToken(
                session = session,
                productToken = productToken,
            )
            if (dbActiveSuggestions.isEmpty()) {
                return@callPrimary JobRun.skip("No active suggestion found for product $productToken")
            }

            val bestImage = dbProduct.getBestImage()

            for (dbActiveSuggestion in dbActiveSuggestions) {
                heroImageSuggestionsManager.handleProductUpdate(
                    session = session,
                    dbActiveSuggestion = dbActiveSuggestion,
                    imageTokens = dbProduct.images.mapTo(mutableSetOf()) { it.token },
                    bestImageToken = bestImage?.token,
                )
            }

            JobRun.done()
        }
    }
}
