package com.faire.catalogs.product_listing_quality

import com.faire.catalogs.persistence.product_listing_quality.queries.ProductListingQualityRecommendationQueries
import com.faire.catalogs.product_listing_quality.service.ProductUpdateRecommendationListener
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Job to check if a description formatting recommendation should be marked as stale
 * after a product's description changes.
 *
 * This is published by [ProductUpdateRecommendationListener] when a product's
 * description is updated.
 */
data class MarkDescriptionFormattingRecommendationStaleJob(
    val productToken: Token<PRODUCT>,
) : MqJob

@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
class MarkDescriptionFormattingRecommendationStaleJobHandler @Inject internal constructor(
    private val transactor: Transactor,
) : JobHandler<MarkDescriptionFormattingRecommendationStaleJob> {

    override fun handle(job: MarkDescriptionFormattingRecommendationStaleJob): JobRun {
        val productToken = job.productToken

        return transactor.callPrimary { session ->
            val existingRecommendation = ProductListingQualityRecommendationQueries
                .findExistingIsExperimentDescriptionFormattingRecommendation(
                    session = session,
                    productToken = productToken,
                )

            if (existingRecommendation == null) {
                return@callPrimary JobRun.skip(
                    "No active description formatting recommendations found for product $productToken",
                )
            }

            existingRecommendation.markStale()
            session.update(existingRecommendation)

            JobRun.done("Marked description formatting recommendation as stale for product $productToken")
        }
    }
}
