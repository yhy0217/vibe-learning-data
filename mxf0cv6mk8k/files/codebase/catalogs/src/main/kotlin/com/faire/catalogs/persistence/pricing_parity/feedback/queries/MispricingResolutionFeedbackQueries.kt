package com.faire.catalogs.persistence.pricing_parity.feedback.queries
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedback
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackTable
import com.faire.common.Token
import com.faire.common.TokenType.MISPRICING_RESOLUTION_FEEDBACK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

/** Queries for [DbCatalogMispricingResolutionFeedback] rows. */
@TagProductArea(ProductArea.PRICING_PARITY)
object MispricingResolutionFeedbackQueries {

    /**
     * Returns the feedback reasons for each token in [tokens], keyed by feedback token.
     * Tokens with no matching feedback row are absent from the result map.
     * Tokens whose feedback row has a null [DbCatalogMispricingResolutionFeedback.reasons] list
     * are mapped to an empty list.
     */
    fun findReasonsByTokens(
        session: ReadSession,
        tokens: Set<Token<MISPRICING_RESOLUTION_FEEDBACK>>,
    ): Map<Token<MISPRICING_RESOLUTION_FEEDBACK>, List<CatalogMispricingResolutionReason>> {
        if (tokens.isEmpty()) return mapOf()
        return session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackTable) { feedbacks ->
            addIn(feedbacks.token, tokens)
        }.list().associate { it.token to (it.reasons ?: listOf()) }
    }

    /**
     * Loads the feedback a brand submitted so its reasons and free-text explanation can be shown
     * alongside the MSRP appeal it relates to. Returns null when no feedback was recorded for
     * [token], letting callers render the appeal without feedback details instead of failing.
     */
    fun findByTokenOrNull(
        session: ReadSession,
        token: Token<MISPRICING_RESOLUTION_FEEDBACK>,
    ): DbCatalogMispricingResolutionFeedback? {
        return session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackTable) { feedbacks ->
            addEq(feedbacks.token, token)
        }.uniqueResult()
    }
}
