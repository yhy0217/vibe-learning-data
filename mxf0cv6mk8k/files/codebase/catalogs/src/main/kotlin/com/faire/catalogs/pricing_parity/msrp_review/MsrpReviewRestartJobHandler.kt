package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.pricing_parity.msrp_review.jobs.MsrpReviewRestartJob
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewEscalationManager
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val RESET_ITEMS_CHUNK_SIZE = 500

/**
 * Handler for [MsrpReviewRestartJob]: resets every item in the audit to pending initial review,
 * de-escalating any still-escalated items so item-level escalation state stays in sync with the
 * audit, then transitions the audit back to [com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState.IN_INITIAL_REVIEW]
 * and clears the completion timestamp and escalation flags. All writes run in a single transaction
 * so the reset is applied atomically.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewRestartJobHandler @Inject internal constructor(
    private val clock: Clock,
    private val transactor: Transactor,
    private val escalationManager: MsrpReviewEscalationManager,
) : JobHandler<MsrpReviewRestartJob> {
    override fun handle(job: MsrpReviewRestartJob): JobRun {
        val itemTokens = transactor.callPrimaryReadOnly { session ->
            MsrpReviewItemQueries.findItemTokensByAudit(session, job.auditToken)
        }

        val commentsByItemToken: Map<Token<MSRP_REVIEW_ITEM>, String> =
            job.itemOpsComments.associate { it.itemToken to it.comment }

        transactor.callPrimary { session ->
            resetReviewsToInitialReview(
                session = session,
                itemTokens = itemTokens,
                commentsByItemToken = commentsByItemToken,
                reviewerToken = job.reviewerToken,
                now = clock.currentDateTime(),
            )
            resetAuditToInitialReview(session, job.auditToken)
        }

        return JobRun.done()
    }

    private fun resetReviewsToInitialReview(
        session: WriteSession,
        itemTokens: List<Token<MSRP_REVIEW_ITEM>>,
        commentsByItemToken: Map<Token<MSRP_REVIEW_ITEM>, String>,
        reviewerToken: Token<USER>,
        now: DateTime,
    ) {
        for (chunk in itemTokens.chunked(RESET_ITEMS_CHUNK_SIZE)) {
            val dbItems = MsrpReviewItemQueries.findByTokensForUpdate(session, chunk)
            val reviewsToDeEscalate = mutableListOf<DbMsrpReviewItem>()
            for (dbItem in dbItems) {
                if (dbItem.isCurrentlyEscalated()) {
                    reviewsToDeEscalate += dbItem
                }
                dbItem.resetInitialReviewAsOpsUser(
                    updatedByOpsUserToken = reviewerToken,
                    comment = commentsByItemToken[dbItem.token],
                )
                session.update(dbItem)
            }
            escalationManager.deEscalateReviewsAsOpsUser(
                session = session,
                reviews = reviewsToDeEscalate,
                deEscalatedAt = now,
                deEscalatedByUserToken = reviewerToken,
                updatedByOpsUserToken = reviewerToken,
            )
        }
    }

    private fun resetAuditToInitialReview(
        session: WriteSession,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
    ) {
        val dbAudit = MsrpReviewAuditQueries.findByTokenOrNull(session, auditToken) ?: return
        if (dbAudit.state != MsrpReviewAuditState.IN_INITIAL_REVIEW) {
            dbAudit.transitionState(session, MsrpReviewAuditState.IN_INITIAL_REVIEW)
        }
        dbAudit.reviewsCompletedAt = null
        dbAudit.setEntireAuditEscalated(session, false)
    }
}
