package com.faire.catalogs.pricing_parity.msrp_review.service

import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewItemBulkUpdater.markItemsAsInitialReviewRequired
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewItemBulkUpdater.markItemsAsQaReviewRequired
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.mapToSet
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Selects which MSRP review items require manual review at each sampling stage.
 *
 * When an audit has not yet been sampled, only a sampled subset of the audit's items is surfaced
 * for manual initial review; all items are surfaced if the audit has already been sampled.
 * Sampling is deferred until every review-required price for a brand has been enqueued so the
 * selection is drawn from the audit's complete item set rather than a partially populated one.
 *
 * After initial review completes, [performQaReviewSelectionMarking] draws a QA sample from the
 * audit's items and marks those selected for secondary review.
 */
@Singleton
internal class MsrpAuditSetupService @Inject internal constructor(
    private val transactor: Transactor,
    private val reviewSampler: MsrpAuditReviewSampler,
) {
    /**
     * Marks items for initial review on any audit whose reviews are now fully created, returning
     * the number of audits marked. When the audit has not yet been sampled, a sampled subset of
     * the audit's items is marked; otherwise every item in the audit is marked.
     */
    fun performInitialReviewSelectionMarking(auditBrandTokens: List<Token<BRAND>>): Int {
        if (auditBrandTokens.isEmpty()) return 0

        val brandTokens = auditBrandTokens.toSet()
        val fullyQueuedBrandTokens = transactor.callPrimaryReadOnly { session ->
            val brandsWithUnqueuedPrices = ProductUniverseProductOptionPriceQueries
                .filterForBrandTokensWithUnqueuedReviewRequiredPrices(session, brandTokens)
            brandTokens - brandsWithUnqueuedPrices
        }

        var auditsMarked = 0
        transactor.callPrimary { session ->
            val fullyQueuedAudits = MsrpReviewAuditQueries.findByBrandTokensAndStates(
                session,
                fullyQueuedBrandTokens,
                setOf(MsrpReviewAuditState.IN_INITIAL_REVIEW),
                isPaused = false,
            )
            val initialReviewRequiredCountByAuditToken = MsrpReviewItemQueries
                .countInitialReviewRequiredItemsByAuditToken(session, fullyQueuedAudits.mapToSet { it.token })
            for (dbAudit in fullyQueuedAudits) {
                val alreadySampledInitialReviews =
                    (initialReviewRequiredCountByAuditToken[dbAudit.token] ?: 0L) > 0L

                val selectedTokens = if (!alreadySampledInitialReviews) {
                    reviewSampler.sampleInitialReviews(session, dbAudit.token)
                } else {
                    // Once an audit has been sampled, require every item (not just the original sample) so
                    // if an audit that later expands with more review items, the sample of initial reviews
                    // isn't biased towards the original set, leaving out the new items.
                    MsrpReviewItemQueries.findItemTokensByAudit(session, dbAudit.token)
                }
                if (selectedTokens.isNotEmpty()) {
                    markItemsAsInitialReviewRequired(session, selectedTokens)
                    auditsMarked++
                }
            }
        }
        return auditsMarked
    }

    /**
     * Samples items for QA review on [auditToken] and marks the selected items as QA-required,
     * returning how many items were sampled. Must be called inside an open write transaction.
     */
    fun performQaReviewSelectionMarking(
        session: WriteSession,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
    ): Int {
        val sampledTokens = reviewSampler.sampleQaReviews(session, auditToken)
        if (sampledTokens.isNotEmpty()) {
            markItemsAsQaReviewRequired(session, sampledTokens)
        }
        return sampledTokens.size
    }
}
