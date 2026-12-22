package com.faire.catalogs.client.events.taxonomy_prediction

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.event.EventStreamName
import com.faire.proto.data.ProductFeedbackData

/**
 * Enqueues a review request for a taxonomy prediction.
 *
 * Emitted in three cases:
 * - A LLaVA, LLM, or offline prediction was applied. TAXONOMY_LMM_PREDICTION_ADMIN_REVIEW_CONFIG controls what % are
 *   sampled.
 * - The LLM fallback was below its confidence threshold. Its guess is not applied and is sent as
 *   [suggestedTaxonomyTypeToken] so the ticket is pre-filled with a Suggested PT; every such prediction is sent.
 * - LLaVA predicted a generic book type and the LLM fallback did not resolve it. The event is sent with [guaranteed]
 *   set, and the monolith opens the ticket without applying the review rate or the per-brand cap.
 *
 * [taxonomyTypeToken] is always the type the product holds after the catalogs write, and the monolith waits for it to
 * replicate. Keeping it accurate on the suggested path means a monolith that predates [suggestedTaxonomyTypeToken]
 * still completes the job (without the suggestion) instead of retrying forever.
 */
@EventStreamName("taxonomy_prediction_review_requests")
data class TaxonomyPredictionReviewRequestEvent(
    val brandToken: Token<BRAND>,
    val productToken: Token<PRODUCT>,
    val taxonomyTypeToken: Token<TAXONOMY_TYPE>?,
    val source: ProductFeedbackData.Source,
    val suggestedTaxonomyTypeToken: Token<TAXONOMY_TYPE>? = null,
    val guaranteed: Boolean = false,
) : CatalogsEvent {
    override fun shardingKey(): String = productToken.id
}
