package com.faire.catalogs.product_listing_quality

import com.faire.catalogs.persistence.product_listing_quality.queries.ProductListingQualityRecommendationQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.product_listing_quality.ProductListingQualityRecommendationState.APPLIED
import com.faire.product_listing_quality.ProductListingQualityRecommendationState.OVERWRITTEN
import com.faire.product_listing_quality.ProductListingQualityRecommendationState.REVERTED
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.ApplicationRule
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.ApplicationRule.APPLY_EDITED
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.ApplicationRule.APPLY_RECOMMENDED
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.ApplicationRule.REVERT
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Job to update the state of real-time description recommendations when a product's
 * description changes.
 *
 * When a brand changes a product's description after a real-time recommendation was applied:
 * - If the description matches the recommended description -> APPLIED
 * - If the description matches the original (replaced) description -> REVERTED
 * - If the description is something else entirely -> OVERWRITTEN
 *
 * The current description is read from the database at execution time (not snapshotted into
 * the job payload) to avoid stale state from out-of-order SQS message processing.
 */
data class UpdateRealTimeDescriptionRecommendationStateJob(
    val productToken: Token<PRODUCT>,
) : MqJob

@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
class UpdateRealTimeDescriptionRecommendationStateJobHandler @Inject internal constructor(
    private val transactor: Transactor,
) : JobHandler<UpdateRealTimeDescriptionRecommendationStateJob> {

    override fun handle(job: UpdateRealTimeDescriptionRecommendationStateJob): JobRun {
        val productToken = job.productToken

        return transactor.callPrimary { session ->
            val currentDescription = ProductQueries.findByToken(session, productToken).description

            val recommendations = ProductListingQualityRecommendationQueries
                .findRealTimeDescriptionRecommendations(
                    session = session,
                    productToken = productToken,
                    states = setOf(APPLIED, OVERWRITTEN, REVERTED),
                )

            if (recommendations.isEmpty()) {
                return@callPrimary JobRun.skip(
                    "No real-time description recommendations found for product $productToken",
                )
            }

            for (recommendation in recommendations) {
                val descriptionRecommendation = recommendation.descriptionRecommendation ?: continue
                val descriptionApplicationUpdate = determineDescriptionApplicationUpdate(
                    currentDescription = currentDescription,
                    recommendedDescription = descriptionRecommendation.recommendedDescription,
                    replacedDescription = descriptionRecommendation.replacedDescription,
                )

                val stateChanged = recommendation.state != descriptionApplicationUpdate.state
                val descriptionFieldsChanged =
                    descriptionRecommendation.applicationRule != descriptionApplicationUpdate.applicationRule ||
                        descriptionRecommendation.overrideDescription != descriptionApplicationUpdate.overrideDescription
                if (!stateChanged && !descriptionFieldsChanged) {
                    continue
                }

                when (descriptionApplicationUpdate.state) {
                    APPLIED -> recommendation.markApplied()
                    REVERTED -> recommendation.revert()
                    OVERWRITTEN -> recommendation.markOverwritten(descriptionApplicationUpdate.overrideDescription)
                    ProductListingQualityRecommendationState.NEW,
                    ProductListingQualityRecommendationState.SKIPPED,
                    ProductListingQualityRecommendationState.STALE,
                    ProductListingQualityRecommendationState.SOFT_DELETED,
                    ProductListingQualityRecommendationState.IS_EXPERIMENT,
                    -> error("Unexpected state: ${descriptionApplicationUpdate.state}")
                }
                if (descriptionFieldsChanged && !stateChanged) {
                    recommendation.bumpVersionForChildEntityUpdate()
                }
                session.update(recommendation)
            }

            JobRun.done("Updated real-time description recommendation state for product $productToken")
        }
    }

    private data class DescriptionApplicationUpdate(
        val state: ProductListingQualityRecommendationState,
        val applicationRule: ApplicationRule,
        val overrideDescription: String?,
    )

    private fun determineDescriptionApplicationUpdate(
        currentDescription: String?,
        recommendedDescription: String,
        replacedDescription: String?,
    ): DescriptionApplicationUpdate {
        val state = when (currentDescription) {
            recommendedDescription -> APPLIED
            replacedDescription -> REVERTED
            else -> OVERWRITTEN
        }

        return DescriptionApplicationUpdate(
            state = state,
            applicationRule = when (state) {
                APPLIED -> APPLY_RECOMMENDED
                REVERTED -> REVERT
                OVERWRITTEN -> APPLY_EDITED
                else -> error("Unexpected state: $state")
            },
            overrideDescription = if (state == OVERWRITTEN) currentDescription else null,
        )
    }
}
