package com.faire.catalogs.persistence.pricing_parity

import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAudit
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/**
 * Ordered path through the state machine from [IN_INITIAL_REVIEW] to [target]. Every
 * target can be reached in a single path through the machine's linear spine:
 * IN_INITIAL_REVIEW → IN_SECONDARY_REVIEW → REVIEWS_COMPLETED → READY_FOR_BRAND.
 * Skipping directly to REVIEWS_COMPLETED is also valid via the zero-sample edge, so we
 * follow the canonical ordered spine and let the state machine enforce legality.
 */
private val SPINE = listOf(
    MsrpReviewAuditState.IN_INITIAL_REVIEW,
    MsrpReviewAuditState.IN_SECONDARY_REVIEW,
    MsrpReviewAuditState.REVIEWS_COMPLETED,
    MsrpReviewAuditState.READY_FOR_BRAND,
)

/**
 * Test-only helper for seeding [DbMsrpReviewAudit] rows in the requested [MsrpReviewAuditState].
 *
 * The underlying [DbMsrpReviewAudit.Factory] always creates audits in [MsrpReviewAuditState.IN_INITIAL_REVIEW];
 * tests that need a different starting state can use this helper and avoid re-implementing the
 * "save → reload → flip state → flush" dance. When audits eventually land via real jobs/tasks,
 * we'll re-route this helper at a single call site rather than touching every test.
 */
@Singleton
class MsrpReviewAuditTestHelper @Inject internal constructor(
    private val auditFactory: DbMsrpReviewAudit.Factory,
    private val transactor: Transactor,
) {
    fun createAudit(
        brandToken: Token<BRAND>,
        state: MsrpReviewAuditState = MsrpReviewAuditState.IN_INITIAL_REVIEW,
        reviewsCompletedAt: DateTime? = null,
        readyForBrandAt: DateTime? = null,
        hasEscalatedItems: Boolean = false,
        isPaused: Boolean = false,
    ): Token<MSRP_REVIEW_AUDIT> {
        return transactor.callPrimary { session ->
            val dbAudit = auditFactory.create(session = session, brandToken = brandToken)
            for (targetState in stateSequenceTo(state).drop(1)) {
                dbAudit.transitionState(session, targetState)
            }
            reviewsCompletedAt?.let { dbAudit.reviewsCompletedAt = it }
            readyForBrandAt?.let { dbAudit.readyForBrandAt = it }
            if (hasEscalatedItems) {
                dbAudit.setHasEscalatedItems(session, true)
            }
            if (isPaused) {
                dbAudit.isPaused = true
                session.update(dbAudit)
            }
            dbAudit.token
        }
    }
}

private fun stateSequenceTo(target: MsrpReviewAuditState): List<MsrpReviewAuditState> {
    val idx = SPINE.indexOf(target)
    require(idx >= 0) { "Unknown state $target" }
    return SPINE.subList(0, idx + 1)
}
