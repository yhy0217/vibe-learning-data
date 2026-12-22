package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAudit
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewInitialReviewBypassStatus
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpAuditAdvancementOutcomeResolver.AuditAdvancementOutcome
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewReferencePriceMatchChecker.ReferencePriceMatchResult
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_AUDIT_REVIEW_BYPASS_CONFIG
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.ReadSession.Companion.BATCH_FETCH_CHUNK_SIZE
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Resolves an MSRP review audit's current state and item counts into the single advancement
 * action the job handler should take, centralizing the initial-review bypass decision driven by
 * [MSRP_AUDIT_REVIEW_BYPASS_CONFIG].
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpAuditAdvancementOutcomeResolver @Inject internal constructor(
    private val settings: Settings,
) {
    sealed interface AuditAdvancementOutcome {
        /**
         * Advance the audit to QA/secondary review. A non-null [bypassStatus] means initial review
         * was skipped for the unreviewed items via sampling, and that verdict must be recorded on
         * those items so downstream writeback applies the auto decision instead of leaving their
         * prices unresolved.
         */
        data class AdvanceToQa(val bypassStatus: MsrpReviewInitialReviewBypassStatus?) : AuditAdvancementOutcome
        data object RequireFullInitialReview : AuditAdvancementOutcome
        data object AdvanceToReviewsCompleted : AuditAdvancementOutcome
        data object NoAction : AuditAdvancementOutcome
    }

    fun resolveOutcome(session: ReadSession, dbAudit: DbMsrpReviewAudit): AuditAdvancementOutcome {
        return when (dbAudit.state) {
            MsrpReviewAuditState.IN_INITIAL_REVIEW -> resolveInitialReviewOutcome(session, dbAudit.token)
            MsrpReviewAuditState.IN_SECONDARY_REVIEW -> resolveQaReviewOutcome(session, dbAudit.token)
            MsrpReviewAuditState.REVIEWS_COMPLETED, MsrpReviewAuditState.READY_FOR_BRAND ->
                AuditAdvancementOutcome.NoAction
        }
    }

    private fun resolveInitialReviewOutcome(
        session: ReadSession,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
    ): AuditAdvancementOutcome {
        val escalatedCount = MsrpReviewItemQueries.countEscalatedItems(session, auditToken)
        if (escalatedCount != 0L) return AuditAdvancementOutcome.NoAction

        val pendingRequiredCount = MsrpReviewItemQueries.countItemsPendingInitialReview(
            session = session,
            auditToken = auditToken,
            selectRequiredReviewsOnly = true,
        )
        if (pendingRequiredCount != 0L) return AuditAdvancementOutcome.NoAction

        val totalCount = MsrpReviewItemQueries.countTotalItemsForAudit(session, auditToken)
        val matchCounts = getReviewReferencePriceMatchCounts(session, auditToken)
        return resolveBypassOutcome(
            matchCount = matchCounts.matchCount,
            mismatchCount = matchCounts.mismatchCount,
            totalCount = totalCount,
        )
    }

    private fun resolveQaReviewOutcome(
        session: ReadSession,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
    ): AuditAdvancementOutcome {
        val pendingQaCount = MsrpReviewItemQueries.countItemsPendingQaReview(session, auditToken)
        if (pendingQaCount != 0L) return AuditAdvancementOutcome.NoAction

        val escalatedCount = MsrpReviewItemQueries.countEscalatedItems(session, auditToken)
        return if (escalatedCount != 0L) {
            AuditAdvancementOutcome.NoAction
        } else {
            AuditAdvancementOutcome.AdvanceToReviewsCompleted
        }
    }

    /**
     * Pure threshold arithmetic for the bypass path: advances once every item has been reviewed
     * (small-audit case, and guaranteed termination after a full-review round), requires a full
     * review when fewer items were reviewed than the configured sample size (for example when the
     * audit grew after sampling), and otherwise advances only if the sampled subset clearly
     * verified or clearly rejected the reference price.
     */
    private fun resolveBypassOutcome(
        matchCount: Long,
        mismatchCount: Long,
        totalCount: Long,
    ): AuditAdvancementOutcome {
        val policy = checkNotNull(settings.get(MSRP_AUDIT_REVIEW_BYPASS_CONFIG).initialReviewFixedPolicy)
        val sampleSize = checkNotNull(policy.manualReviewSampleSize)
        val autoVerify = checkNotNull(policy.autoVerifyMatchThreshold)
        val autoReject = checkNotNull(policy.autoRejectMismatchThreshold)
        val reviewedSampleCount = matchCount + mismatchCount

        return when {
            reviewedSampleCount == totalCount -> AuditAdvancementOutcome.AdvanceToQa(bypassStatus = null)
            reviewedSampleCount < sampleSize -> {
                // Fewer required reviews completed than the configured sample size, so the sample
                // is too small to decide bypass. This happens when the audit initially had fewer
                // total items than the sample size, but more items were added afterward.
                // Re-sampling now would bias the outcome, so require review of every remaining
                // item in the audit instead of sampling again.
                AuditAdvancementOutcome.RequireFullInitialReview
            }
            matchCount >= autoVerify ->
                AuditAdvancementOutcome.AdvanceToQa(bypassStatus = MsrpReviewInitialReviewBypassStatus.AUTO_VERIFIED)
            mismatchCount >= autoReject ->
                AuditAdvancementOutcome.AdvanceToQa(bypassStatus = MsrpReviewInitialReviewBypassStatus.AUTO_REJECTED)
            else -> AuditAdvancementOutcome.RequireFullInitialReview
        }
    }

    private data class ReviewReferencePriceMatchCounts(val matchCount: Long, val mismatchCount: Long)

    private fun getReviewReferencePriceMatchCounts(
        session: ReadSession,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
    ): ReviewReferencePriceMatchCounts {
        val reviewedOptions = MsrpReviewItemQueries.findReviewedItemOptionsWithPricesByAudit(
            session = session,
            auditToken = auditToken,
            selectRequiredReviewsOnly = true,
        )
        val referenceMsrpByPriceToken = reviewedOptions
            .mapToSet { it.productUniversePriceToken }
            .chunked(BATCH_FETCH_CHUNK_SIZE)
            .flatMap { priceTokenChunk ->
                ProductUniverseProductOptionPriceQueries.findByTokens(session, priceTokenChunk)
            }
            .associate { it.token to it.referenceMsrp }
        val matchResults = MsrpReviewReferencePriceMatchChecker.batchCompareReviewPricesWithReferencePrices(
            reviewedOptions,
            referenceMsrpByPriceToken,
        )
        val matchCount = matchResults.count {
            it.referencePriceMatch is ReferencePriceMatchResult.Match
        }.toLong()
        val mismatchCount = matchResults.size - matchCount
        return ReviewReferencePriceMatchCounts(matchCount = matchCount, mismatchCount = mismatchCount.toLong())
    }
}
