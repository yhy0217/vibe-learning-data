package com.faire.catalogs.pricing_parity.brand_appeals.service

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.pricing_parity.AppealDecision
import com.faire.proto.pricing_parity.ResolutionType
import com.faire.proto.pricing_parity.ViolationState
import com.faire.proto.pricing_parity.brand_appeals.BrandAppealDecision.VisibilityRestoration
import org.joda.time.DateTime

/**
 * Combines the appeal rows of one wholesale appeal submission, one per audit that had open violations, into a
 * single decision and coverage. The submission is undecided while any row is, approved only when every row is,
 * and otherwise rejected, so a mixed outcome reads as rejected.
 *
 * Each row covers its audit's violations as the backend pricing parity admin views of an appeal do: while
 * undecided, the violations moved to IN_REVIEW by the submission; once approved, the violations the approval
 * resolved; once rejected, the violations not resolved before the decision. `productCount` counts distinct
 * products across all rows.
 *
 * A product stays delisted while it has a DELISTED violation, or an IN_REVIEW one while it is not for sale, on
 * any of the brand's audits. An approved submission reports restored visibility only when it resolved at least
 * one previously delisted violation and none of those products is still kept delisted that way
 * ([blockedProductTokens] of [resolve]).
 */
@TagProductArea(ProductArea.PRICING_PARITY)
internal object WholesaleAppealCoverageResolver {

    data class AppealViolation(
        val productToken: Token<PRODUCT>,
        val violationState: ViolationState,
        val resolutionType: ResolutionType?,
        val resolvedAt: DateTime?,
        val firstDelistedAt: DateTime?,
    )

    data class AuditAppeal(
        val decision: AppealDecision?,
        val decidedAt: DateTime?,
        val violations: List<AppealViolation>,
    )

    data class Coverage(
        val decision: AppealDecision?,
        val decidedAt: DateTime?,
        val productCount: Long,
        val visibilityRestoration: VisibilityRestoration,
    )

    /** The submission's decision: null while any row is undecided, APPROVED when all are, otherwise REJECTED. */
    fun submissionDecision(appeals: List<AuditAppeal>): AppealDecision? = when {
        appeals.any { it.decision.isUndecided() } -> null
        appeals.all { it.decision == AppealDecision.APPROVED } -> AppealDecision.APPROVED
        else -> AppealDecision.REJECTED
    }

    fun resolve(
        appeals: List<AuditAppeal>,
        blockedProductTokens: Set<Token<PRODUCT>>,
    ): Coverage {
        val decision = submissionDecision(appeals)
        val coveredViolations = appeals.flatMap { it.coveredViolations() }
        val previouslyDelistedProducts = coveredViolations
            .filter { it.firstDelistedAt != null }
            .mapToSet { it.productToken }
        val visibilityRestored = decision == AppealDecision.APPROVED &&
            previouslyDelistedProducts.isNotEmpty() &&
            previouslyDelistedProducts.none { it in blockedProductTokens }
        return Coverage(
            decision = decision,
            decidedAt = if (decision == null) null else appeals.mapNotNull { it.decidedAt }.maxOrNull(),
            productCount = coveredViolations.mapToSet { it.productToken }.size.toLong(),
            visibilityRestoration = if (visibilityRestored) {
                VisibilityRestoration.RESTORED
            } else {
                VisibilityRestoration.NOT_APPLICABLE
            },
        )
    }

    private fun AuditAppeal.coveredViolations(): List<AppealViolation> = when (decision) {
        AppealDecision.APPROVED -> violations.filter { it.resolutionType == ResolutionType.APPEALED }
        AppealDecision.REJECTED -> violations.filter { it.isUnresolvedAt(decidedAt) }
        AppealDecision.APPEAL_DECISION_UNKNOWN, null -> violations.filter {
            it.violationState == ViolationState.IN_REVIEW
        }
    }

    private fun AppealDecision?.isUndecided(): Boolean = this == null || this == AppealDecision.APPEAL_DECISION_UNKNOWN

    private fun AppealViolation.isUnresolvedAt(time: DateTime?): Boolean =
        resolvedAt == null || time == null || !resolvedAt.isBefore(time)
}
