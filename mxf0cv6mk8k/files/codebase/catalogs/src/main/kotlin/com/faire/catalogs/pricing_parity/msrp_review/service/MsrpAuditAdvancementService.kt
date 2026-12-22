package com.faire.catalogs.pricing_parity.msrp_review.service

import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAudit
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewInitialReviewBypassStatus
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpAuditAdvancementOutcomeResolver.AuditAdvancementOutcome
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewItemBulkUpdater.markItemsAsInitialReviewRequired
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewItemBulkUpdater.markItemsWithInitialReviewBypassStatus
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

/**
 * Advances one MSRP review audit through its state machine. The advancement decision is resolved
 * in a primary read-only transaction via [MsrpAuditAdvancementOutcomeResolver]; the resulting
 * action is then executed in a primary write transaction only when advancement is required.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpAuditAdvancementService @Inject internal constructor(
    private val clock: Clock,
    private val transactor: Transactor,
    private val msrpAuditSetupService: MsrpAuditSetupService,
    private val outcomeResolver: MsrpAuditAdvancementOutcomeResolver,
) {
    fun processAudit(auditToken: Token<MSRP_REVIEW_AUDIT>) {
        val outcome = transactor.callPrimaryReadOnly { session ->
            val dbAudit = MsrpReviewAuditQueries.findByTokenOrNull(session, auditToken)
            if (dbAudit == null || dbAudit.isPaused) return@callPrimaryReadOnly null
            outcomeResolver.resolveOutcome(session, dbAudit)
        }
        if (outcome == null || outcome == AuditAdvancementOutcome.NoAction) return

        applyOutcome(auditToken, outcome)
    }

    private fun applyOutcome(auditToken: Token<MSRP_REVIEW_AUDIT>, outcome: AuditAdvancementOutcome) {
        transactor.callPrimary { session ->
            val dbAudit = MsrpReviewAuditQueries.findByTokenOrNull(session, auditToken) ?: return@callPrimary
            // Re-check inside the write transaction: another worker may have paused this audit
            // between the read-only resolution above and acquiring the write row, which is a safe
            // no-op to skip. Any other state mismatch below is unexpected, since the resolver
            // already validated the audit's state before computing this outcome.
            if (dbAudit.isPaused) return@callPrimary
            when (outcome) {
                is AuditAdvancementOutcome.AdvanceToQa -> advanceToQaReview(session, dbAudit, outcome.bypassStatus)
                AuditAdvancementOutcome.RequireFullInitialReview -> returnForFullInitialReview(session, dbAudit)
                AuditAdvancementOutcome.AdvanceToReviewsCompleted -> advanceToReviewsCompleted(session, dbAudit)
                AuditAdvancementOutcome.NoAction -> {}
            }
        }
    }

    private fun advanceToQaReview(
        session: WriteSession,
        dbAudit: DbMsrpReviewAudit,
        bypassStatus: MsrpReviewInitialReviewBypassStatus?,
    ) {
        check(dbAudit.state == MsrpReviewAuditState.IN_INITIAL_REVIEW) {
            "Cannot advance audit ${dbAudit.token} to QA review from state ${dbAudit.state}"
        }
        if (bypassStatus != null) {
            // Initial review was skipped for the unreviewed items via sampling, so record the auto
            // verdict on them; otherwise downstream writeback has no decision to apply and leaves
            // their prices unresolved.
            val pendingItemTokens = MsrpReviewItemQueries.findItemTokensPendingInitialReview(session, dbAudit.token)
            markItemsWithInitialReviewBypassStatus(session, pendingItemTokens, bypassStatus)
        }
        dbAudit.transitionState(session, MsrpReviewAuditState.IN_SECONDARY_REVIEW)
        logger.info(
            "msrp_audit_advanced_to_qa_review",
            mapOf("auditToken" to dbAudit.token.id),
        )
        // `sampledCount` only reflects newly-sampled tokens; an item already carrying
        // `qaReviewRequired = true` from a targeted QA hold (see MsrpReviewQaHoldRouter) would
        // otherwise be silently skipped and the audit would enforce without a second review.
        val sampledCount = msrpAuditSetupService.performQaReviewSelectionMarking(session, dbAudit.token)
        if (sampledCount == 0 && MsrpReviewItemQueries.countItemsPendingQaReview(session, dbAudit.token) == 0L) {
            advanceToReviewsCompleted(session, dbAudit)
        }
    }

    private fun returnForFullInitialReview(session: WriteSession, dbAudit: DbMsrpReviewAudit) {
        check(dbAudit.state == MsrpReviewAuditState.IN_INITIAL_REVIEW) {
            "Cannot return audit ${dbAudit.token} for full initial review from state ${dbAudit.state}"
        }
        val itemTokens = MsrpReviewItemQueries.findItemTokensByAudit(session, dbAudit.token)
        markItemsAsInitialReviewRequired(session, itemTokens)
        logger.info(
            "msrp_audit_require_full_initial_review",
            mapOf("auditToken" to dbAudit.token.id),
        )
    }

    private fun advanceToReviewsCompleted(session: WriteSession, dbAudit: DbMsrpReviewAudit) {
        check(dbAudit.state == MsrpReviewAuditState.IN_SECONDARY_REVIEW) {
            "Cannot advance audit ${dbAudit.token} to reviews completed from state ${dbAudit.state}"
        }
        dbAudit.transitionState(session, MsrpReviewAuditState.REVIEWS_COMPLETED)
        dbAudit.reviewsCompletedAt = clock.currentDateTime()
        session.update(dbAudit)
        logger.info(
            "msrp_audit_reviews_completed",
            mapOf("auditToken" to dbAudit.token.id),
        )
    }
}
