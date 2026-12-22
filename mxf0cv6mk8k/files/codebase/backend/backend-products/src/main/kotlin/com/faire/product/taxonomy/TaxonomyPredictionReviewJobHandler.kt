// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.taxonomy

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductFeedbackRecorder
import com.faire.product.ProductQueries
import com.faire.proto.data.ProductFeedbackData
import com.faire.proto.data.ProductFeedbackData.Source.CATEGORY_OUTLIER
import com.faire.proto.data.ProductFeedbackData.Source.EXTERNAL_REVIEW_QA_REPROCESS
import com.faire.proto.data.ProductFeedbackData.Source.INTERNAL_SUBMISSION
import com.faire.proto.data.ProductFeedbackData.Source.LLAVA_PREDICTION
import com.faire.proto.data.ProductFeedbackData.Source.LLM_PREDICTION
import com.faire.proto.data.ProductFeedbackData.Source.NO_TAXONOMY
import com.faire.proto.data.ProductFeedbackData.Source.OFFLINE_PREDICTION
import com.faire.proto.data.ProductFeedbackData.Source.RANDOM_SAMPLE
import com.faire.proto.data.ProductFeedbackData.Source.SOURCE_UNKNOWN
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.TAXONOMY)

/**
 * @param taxonomyTypeToken Type catalogs expects on the product once its write replicates. Null means the product
 *   is expected to be untyped.
 * @param suggestedTaxonomyTypeToken LLM guess to pre-fill as Suggested PT. Set for below-threshold fallback,
 *   where the guess is intentionally not applied to the product.
 * @param guaranteed Skips the review rate and the per-brand cap when the predicted-type ticket is created.
 */
data class TaxonomyPredictionReviewJob(
    val productToken: Token<PRODUCT>,
    val taxonomyTypeToken: Token<TAXONOMY_TYPE>?,
    val source: ProductFeedbackData.Source,
    val suggestedTaxonomyTypeToken: Token<TAXONOMY_TYPE>? = null,
    val guaranteed: Boolean = false,
) : MqJob

/**
 * Writes taxonomy review-queue tickets after catalogs requests a prediction audit.
 *
 * Catalogs publishes [com.faire.catalogs.client.events.taxonomy_prediction.TaxonomyPredictionReviewRequestEvent];
 * the monolith consumes it and enqueues this job so the product row can finish replicating.
 *
 * Every job retries until the replicated product type matches [TaxonomyPredictionReviewJob.taxonomyTypeToken],
 * because the ticket snapshots the product's current type at creation and reviewers compare against it.
 *
 * Once in sync, a job with [TaxonomyPredictionReviewJob.suggestedTaxonomyTypeToken] (below-threshold LLM fallback)
 * creates a ticket pre-filled with that Suggested PT. Other jobs create a predicted-type ticket (LLaVA / LLM /
 * offline) with no suggestion.
 */
@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class TaxonomyPredictionReviewJobHandler @Inject constructor(
    private val feedbackRecorder: ProductFeedbackRecorder,
    private val transactor: Transactor,
) : JobHandler<TaxonomyPredictionReviewJob> {
    override fun handle(job: TaxonomyPredictionReviewJob): JobRun {
        return transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByTokenOrNull(session, job.productToken)

            if (dbProduct == null) {
                return@callPrimary JobRun.tryLater("Product not yet replicated: ${job.productToken}")
            }

            if (dbProduct.taxonomyTypeToken != job.taxonomyTypeToken) {
                return@callPrimary JobRun.tryLater(
                    "Product ${job.productToken} taxonomy type is not in sync with job: ${job.taxonomyTypeToken}. " +
                        "Current taxonomy type: ${dbProduct.taxonomyTypeToken}",
                )
            }

            val suggestedTaxonomyTypeToken = job.suggestedTaxonomyTypeToken
            if (suggestedTaxonomyTypeToken != null) {
                feedbackRecorder.createReviewForSuggestedTaxonomyType(
                    productToken = dbProduct.token,
                    suggestedTaxonomyTypeToken = suggestedTaxonomyTypeToken,
                    source = job.source,
                )
                return@callPrimary JobRun.done()
            }

            when (job.source) {
                LLAVA_PREDICTION,
                LLM_PREDICTION,
                -> {
                    feedbackRecorder.createReviewForPredictedTaxonomyType(
                        productToken = dbProduct.token,
                        source = job.source,
                        guaranteed = job.guaranteed,
                    )
                }
                OFFLINE_PREDICTION -> {
                    feedbackRecorder.createReviewForOfflineTaxonomyTypePrediction(dbProduct.token)
                }
                SOURCE_UNKNOWN,
                INTERNAL_SUBMISSION,
                NO_TAXONOMY,
                CATEGORY_OUTLIER,
                RANDOM_SAMPLE,
                EXTERNAL_REVIEW_QA_REPROCESS,
                -> {
                    logger.warn("Unhandled taxonomy prediction review request source: ${job.source}")
                }
            }

            JobRun.done()
        }
    }
}
