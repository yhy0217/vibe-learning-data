package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAudit
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/**
 * Keeps the escalation state of review items and the `hasEscalatedItems` flag on their owning audit
 * in sync. The audit flag drives paginated query filtering, so it must always reflect whether any
 * item in the audit is currently escalated. Callers batch items that share a single audit and let
 * this manager update both sides together.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewEscalationManager @Inject internal constructor() {
    /**
     * Escalates every item in [reviews] and flags their shared audit as having escalated items.
     * [reviews] must all belong to the same audit.
     */
    fun escalateReviewsAsOpsUser(
        session: WriteSession,
        reviews: List<DbMsrpReviewItem>,
        escalatedAt: DateTime,
    ) {
        if (reviews.isEmpty()) return

        val dbAudit = resolveSharedAudit(session, reviews)
        for (dbReview in reviews) {
            dbReview.escalate(escalatedAt)
            session.update(dbReview)
        }
        dbAudit.setHasEscalatedItems(session, true)
    }

    /**
     * De-escalates every item in [reviews], then clears the shared audit's escalated flag once no
     * escalated items remain in it. [reviews] must all belong to the same audit.
     */
    fun deEscalateReviewsAsOpsUser(
        session: WriteSession,
        reviews: List<DbMsrpReviewItem>,
        deEscalatedAt: DateTime,
        deEscalatedByUserToken: Token<USER>,
        updatedByOpsUserToken: Token<USER>,
    ) {
        if (reviews.isEmpty()) return

        val dbAudit = resolveSharedAudit(session, reviews)
        for (dbReview in reviews) {
            dbReview.deEscalateAsOpsUser(
                deEscalatedAt = deEscalatedAt,
                deEscalatedByUserToken = deEscalatedByUserToken,
                updatedByOpsUserToken = updatedByOpsUserToken,
            )
            session.update(dbReview)
        }
        if (MsrpReviewItemQueries.countEscalatedItems(session, dbAudit.token) == 0L) {
            dbAudit.setHasEscalatedItems(session, false)
        }
    }

    private fun resolveSharedAudit(
        session: WriteSession,
        reviews: List<DbMsrpReviewItem>,
    ): DbMsrpReviewAudit {
        val auditTokens = reviews.mapTo(mutableSetOf()) { it.auditToken }
        check(auditTokens.size == 1) {
            "Expected all MSRP review items to belong to a single audit but found audits: $auditTokens"
        }
        return reviews.first().audit
    }
}
