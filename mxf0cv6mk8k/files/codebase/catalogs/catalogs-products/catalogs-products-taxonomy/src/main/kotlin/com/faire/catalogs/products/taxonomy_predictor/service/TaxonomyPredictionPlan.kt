package com.faire.catalogs.products.taxonomy_predictor.service

import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.proto.data.ProductFeedbackData
import com.faire.proto.data.TaxonomyType

/**
 * What [ProductTaxonomyTypeUpdater] does with a prediction once the stored type is confirmed unchanged.
 *
 * @property write The `INFERRED_BY_DS` taxonomy write, or null to leave the stored type untouched.
 * @property review The review to queue after the write, or null for none.
 */
internal data class TaxonomyPredictionPlan(
    val write: TaxonomyWrite?,
    val review: ReviewRequest?,
) {
    data class TaxonomyWrite(val taxonomyType: TaxonomyType?)

    sealed interface ReviewRequest {
        data class AuditSample(
            val predictedTaxonomyTypeToken: Token<TAXONOMY_TYPE>?,
            val source: ProductFeedbackData.Source,
        ) : ReviewRequest

        data class GuaranteedAudit(
            val predictedTaxonomyTypeToken: Token<TAXONOMY_TYPE>?,
            val source: ProductFeedbackData.Source,
        ) : ReviewRequest

        data class Suggestion(
            val expectedTaxonomyTypeToken: Token<TAXONOMY_TYPE>?,
            val suggestedTaxonomyTypeToken: Token<TAXONOMY_TYPE>,
            val source: ProductFeedbackData.Source,
        ) : ReviewRequest
    }

    companion object {
        val SKIP = TaxonomyPredictionPlan(write = null, review = null)
    }
}
