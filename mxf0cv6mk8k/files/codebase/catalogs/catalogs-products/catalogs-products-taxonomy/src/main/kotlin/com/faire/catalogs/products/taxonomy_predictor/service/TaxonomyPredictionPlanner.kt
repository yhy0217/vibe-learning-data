package com.faire.catalogs.products.taxonomy_predictor.service

import com.faire.catalogs.products.taxonomy_predictor.service.TaxonomyPredictionPlan.Companion.SKIP
import com.faire.catalogs.products.taxonomy_predictor.service.TaxonomyPredictionPlan.ReviewRequest.AuditSample
import com.faire.catalogs.products.taxonomy_predictor.service.TaxonomyPredictionPlan.ReviewRequest.GuaranteedAudit
import com.faire.catalogs.products.taxonomy_predictor.service.TaxonomyPredictionPlan.ReviewRequest.Suggestion
import com.faire.catalogs.products.taxonomy_predictor.service.TaxonomyPredictionPlan.TaxonomyWrite
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.product.ProductCreationSource
import com.faire.products.taxonomy_predictor.ProductTaxonomyTypePredictor.ProductTaxonomyPrediction
import com.faire.products.taxonomy_predictor.TaxonomyTypePredictionProduct
import com.faire.proto.data.Product.CreatedBy.BPO
import com.faire.proto.data.Product.CreatedBy.FAIRE
import com.faire.proto.data.ProductFeedbackData.Source.LLAVA_PREDICTION
import com.faire.proto.data.ProductFeedbackData.Source.LLM_PREDICTION
import com.faire.proto.data.ProductFeedbackData.Source.NO_TAXONOMY
import com.faire.proto.data.ProductFeedbackData.Source.OFFLINE_PREDICTION

private val FAIRE_ASSIST_CREATION_SOURCES = setOf(FAIRE, BPO)

/**
 * Turns a taxonomy prediction into a [TaxonomyPredictionPlan]: what to write onto the product and which review to
 * queue. The planner has no side effects. [ProductTaxonomyTypeUpdater] executes the plan only while the stored type
 * still matches the snapshot the prediction was made from.
 *
 * | Prediction                           | Write          | Review                               |
 * |--------------------------------------|----------------|--------------------------------------|
 * | Ineligible, or nothing to apply      | none           | none                                 |
 * | Predicted type + LLM suggestion      | predicted type | [Suggestion] (LLM_PREDICTION)        |
 * | Type served by the LLM               | predicted type | [AuditSample] (LLM_PREDICTION)       |
 * | Book type from LLaVA, LLM unresolved | predicted type | [GuaranteedAudit] (LLM_PREDICTION)    |
 * | Type predicted by LLaVA              | predicted type | [AuditSample] (LLAVA_PREDICTION)     |
 * | LLM suggestion only                  | none           | [Suggestion] (NO_TAXONOMY)           |
 * | Nothing, and a null write is allowed | null           | none                                 |
 *
 * When adding a case, keep these rules:
 * - Queue at most one review per prediction. [AuditSample], [GuaranteedAudit] and [Suggestion] land in the same
 *   review queue. [GuaranteedAudit] skips the review rate and the per-brand cap; a pending ticket still blocks it.
 * - A [Suggestion]'s expected type must equal the product's type after the write. The monolith waits for that type
 *   before it opens the ticket.
 * - Only null-write when no ticket will carry a suggestion. An `INFERRED_BY_DS` null write opens a blank
 *   No Taxonomy ticket and, for Faire-assist products, clears the existing type.
 */
internal object TaxonomyPredictionPlanner {
    fun plan(
        prediction: ProductTaxonomyPrediction,
        product: TaxonomyTypePredictionProduct,
        productCreationSource: ProductCreationSource,
    ): TaxonomyPredictionPlan {
        if (!prediction.eligibleForPrediction) {
            return SKIP
        }

        val predicted = prediction.predictedTaxonomyType
        val suggested = prediction.suggestedReviewTaxonomyType?.token?.toToken<TAXONOMY_TYPE>()

        if (predicted != null && suggested != null) {
            // LLaVA fell back to a generic book type: keep it, and let reviewers compare it with the LLM's pick.
            val review = Suggestion(
                expectedTaxonomyTypeToken = predicted.token?.toToken(),
                suggestedTaxonomyTypeToken = suggested,
                source = LLM_PREDICTION,
            )
            return TaxonomyPredictionPlan(write = TaxonomyWrite(predicted), review = review)
        }

        if (predicted != null && prediction.bookTypeUnresolvedByLlm) {
            val review = GuaranteedAudit(
                predictedTaxonomyTypeToken = predicted.token?.toToken(),
                source = LLM_PREDICTION,
            )
            return TaxonomyPredictionPlan(write = TaxonomyWrite(predicted), review = review)
        }

        if (predicted != null) {
            val review = AuditSample(
                predictedTaxonomyTypeToken = predicted.token?.toToken(),
                source = if (prediction.servedByLlm) LLM_PREDICTION else LLAVA_PREDICTION,
            )
            return TaxonomyPredictionPlan(write = TaxonomyWrite(predicted), review = review)
        }

        if (suggested != null) {
            // The suggestion ticket replaces the blank ticket a null write would open, and the current type is kept.
            val review = Suggestion(
                expectedTaxonomyTypeToken = product.taxonomyType?.token?.toToken(),
                suggestedTaxonomyTypeToken = suggested,
                source = NO_TAXONOMY,
            )
            return TaxonomyPredictionPlan(write = null, review = review)
        }

        if (canWriteNull(product, productCreationSource)) {
            return TaxonomyPredictionPlan(write = TaxonomyWrite(null), review = null)
        }

        return SKIP
    }

    fun planBooksFallbackBackfill(
        prediction: ProductTaxonomyPrediction,
        currentTaxonomyTypeToken: Token<TAXONOMY_TYPE>,
    ): TaxonomyPredictionPlan {
        val predicted = prediction.predictedTaxonomyType
        if (predicted != null) {
            return TaxonomyPredictionPlan(write = TaxonomyWrite(predicted), review = null)
        }

        val suggested = prediction.suggestedReviewTaxonomyType?.token?.toToken<TAXONOMY_TYPE>()
            ?: return SKIP
        return TaxonomyPredictionPlan(
            write = null,
            review = Suggestion(
                expectedTaxonomyTypeToken = currentTaxonomyTypeToken,
                suggestedTaxonomyTypeToken = suggested,
                source = OFFLINE_PREDICTION,
            ),
        )
    }

    private fun canWriteNull(product: TaxonomyTypePredictionProduct, productCreationSource: ProductCreationSource) =
        !product.hasUserDefinedTaxonomyType || productCreationSource.createdBy in FAIRE_ASSIST_CREATION_SOURCES
}
