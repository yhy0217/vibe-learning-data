package com.faire.catalogs.pricing_parity.issue_cycle.service

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.APPEAL_APPROVED
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.APPEAL_DENIED
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.NO_ACTION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.NO_VIOLATIONS
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.PARTIAL_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.OVERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.UNDERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycleRefreshDecision.CloseOpenCycle
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.joda.time.DateTime

private const val REMEDIATION_MAX_CYCLE_DAYS = 30

internal data class BatchCycleCloseInput(
    val cycle: OpenBatchCycleSnapshot,
    val issues: List<MsrpMispricingIssueSnapshot>,
    val msrpAppeal: AppealDecisionSnapshot?,
    val catalogProductCount: Int,
    val wsp: WholesalePriceAuditSnapshot? = null,
)

internal data class OpenBatchCycleSnapshot(
    val program: PricingProgram,
    val windowStart: DateTime,
    val firstCaptureAt: DateTime?,
    val actionDeadlineAt: DateTime?,
    val cooldownBlockExpiresAt: DateTime,
    val countAsViolation: Boolean,
)

internal sealed interface BatchCycleCloseDecision {
    data class Keep(val reason: BatchCycleKeepReason) : BatchCycleCloseDecision

    data object StuckInReview : BatchCycleCloseDecision

    data class Close(val close: CloseOpenCycle) : BatchCycleCloseDecision
}

internal enum class BatchCycleKeepReason {
    APPEAL_OPEN,
    AWAITING_OUTREACH,
    BEFORE_DEADLINE,
    REMEDIATION_IN_PROGRESS,
    UNSUPPORTED_PROGRAM,
}

@TagProductArea(ProductArea.PRICING_PARITY)
internal object BatchCycleCloseCalculator {
    fun decide(input: BatchCycleCloseInput, now: DateTime): BatchCycleCloseDecision {
        val cycle = input.cycle
        return when (cycle.program) {
            MSRP_ENFORCEMENT -> decideEnforcement(
                input = input,
                issues = issuesInCycle(input).filter { it.isEgregious },
                appeal = input.msrpAppeal,
                now = now,
            )
            AMAZON_ENFORCEMENT -> decideEnforcement(
                input = input,
                issues = issuesInCycle(input).filter { it.isEgregious },
                appeal = null,
                now = now,
            )
            OVERPRICE_REMEDIATION, UNDERPRICE_REMEDIATION -> decideRemediation(cycle, issuesInCycle(input), now)
            WSP_ENFORCEMENT -> decideWsp(input, now)
        }
    }

    private fun issuesInCycle(input: BatchCycleCloseInput): List<MsrpMispricingIssueSnapshot> {
        val firstCaptureAt = input.cycle.firstCaptureAt
        return MispricingCycleResolver.issuesForProgram(input.issues, input.cycle.program)
            .filter { firstCaptureAt == null || !it.capturedAt.isBefore(firstCaptureAt) }
    }

    private fun decideEnforcement(
        input: BatchCycleCloseInput,
        issues: List<MsrpMispricingIssueSnapshot>,
        appeal: AppealDecisionSnapshot?,
        now: DateTime,
    ): BatchCycleCloseDecision {
        val cycle = input.cycle
        val inCycleAppeal = appeal?.takeIf { it.isInCycle(cycle.windowStart) }
        if (inCycleAppeal?.isOpen == true) return BatchCycleCloseDecision.Keep(BatchCycleKeepReason.APPEAL_OPEN)

        val hasUnresolved = issues.any { it.isUnresolved }
        val countAsViolation = cycle.countAsViolation ||
            MispricingCycleResolver.countsAsEnforcementViolation(issues, input.catalogProductCount)
        val appealClose = inCycleAppeal?.let { appealCloseOrNull(it, hasUnresolved, countAsViolation) }
        if (appealClose != null) return BatchCycleCloseDecision.Close(appealClose)

        if (issues.isNotEmpty() && issues.none { it.needsAction() || it.isRemediated }) {
            return BatchCycleCloseDecision.Close(
                CloseOpenCycle(
                    windowEnd = now,
                    closeReason = NO_VIOLATIONS,
                    cooldownStartsAt = null,
                    countAsViolation = false,
                ),
            )
        }

        val deadline = cycle.actionDeadlineAt
        val beforeDeadline = deadline == null || now.isBefore(deadline)
        val close = if (beforeDeadline && issues.any { it.needsAction() }) {
            null
        } else {
            MispricingCycleResolver.determineCloseDetails(
                hasUnresolved = hasUnresolved,
                hasRemediated = issues.any { it.isRemediated },
                lastRemediatedAt = MispricingCycleResolver.lastRemediatedAt(issues),
                deadline = deadline,
                now = now,
                downrankAtDeadline = true,
                countAsViolation = countAsViolation,
            )
        }
        return when {
            close != null -> BatchCycleCloseDecision.Close(close)
            deadline != null -> BatchCycleCloseDecision.Keep(BatchCycleKeepReason.BEFORE_DEADLINE)
            now.isBefore(cycle.cooldownBlockExpiresAt) ->
                BatchCycleCloseDecision.Keep(BatchCycleKeepReason.AWAITING_OUTREACH)
            else -> BatchCycleCloseDecision.StuckInReview
        }
    }

    private fun appealCloseOrNull(
        appeal: AppealDecisionSnapshot,
        hasUnresolved: Boolean,
        countAsViolation: Boolean,
    ): CloseOpenCycle? {
        val decidedAt = appeal.decidedAt ?: return null
        val approved = appeal.approved ?: return null
        return when {
            approved && !hasUnresolved -> CloseOpenCycle(
                windowEnd = decidedAt,
                closeReason = APPEAL_APPROVED,
                cooldownStartsAt = decidedAt,
                countAsViolation = false,
            )
            else -> CloseOpenCycle(
                windowEnd = decidedAt,
                closeReason = APPEAL_DENIED,
                cooldownStartsAt = decidedAt,
                countAsViolation = countAsViolation,
            )
        }
    }

    private fun decideWsp(input: BatchCycleCloseInput, now: DateTime): BatchCycleCloseDecision {
        val cycle = input.cycle
        val audit = input.wsp ?: return BatchCycleCloseDecision.Keep(BatchCycleKeepReason.UNSUPPORTED_PROGRAM)
        val appeal = audit.appeal
        if (appeal?.isOpen == true) return BatchCycleCloseDecision.Keep(BatchCycleKeepReason.APPEAL_OPEN)

        val hasUnresolved = audit.unresolvedCount > 0
        val countAsViolation = cycle.countAsViolation ||
            MispricingCycleResolver.exceedsViolationPercentThreshold(
                issueProductCount = audit.violationProductCount,
                catalogProductCount = input.catalogProductCount,
            )
        val appealClose = appeal?.let { appealCloseOrNull(it, hasUnresolved, countAsViolation) }
        if (appealClose != null) return BatchCycleCloseDecision.Close(appealClose)

        val hasRemediated = audit.remediatedCount > 0
        if (!hasUnresolved && !hasRemediated && (audit.deadlineAt != null || cycle.actionDeadlineAt != null)) {
            return BatchCycleCloseDecision.Close(
                CloseOpenCycle(
                    windowEnd = now,
                    closeReason = NO_VIOLATIONS,
                    cooldownStartsAt = null,
                    countAsViolation = false,
                ),
            )
        }

        val deadline = cycle.actionDeadlineAt
        if (deadline == null) {
            return if (now.isBefore(cycle.cooldownBlockExpiresAt)) {
                BatchCycleCloseDecision.Keep(BatchCycleKeepReason.AWAITING_OUTREACH)
            } else {
                BatchCycleCloseDecision.StuckInReview
            }
        }

        val close = MispricingCycleResolver.determineCloseDetails(
            hasUnresolved = hasUnresolved,
            hasRemediated = hasRemediated,
            lastRemediatedAt = audit.lastRemediatedAt,
            deadline = deadline,
            now = now,
            downrankAtDeadline = true,
            countAsViolation = countAsViolation,
        )
        return if (close != null) {
            BatchCycleCloseDecision.Close(close)
        } else {
            BatchCycleCloseDecision.Keep(BatchCycleKeepReason.BEFORE_DEADLINE)
        }
    }

    private fun decideRemediation(
        cycle: OpenBatchCycleSnapshot,
        issues: List<MsrpMispricingIssueSnapshot>,
        now: DateTime,
    ): BatchCycleCloseDecision {
        val hasRemediated = issues.any { it.isRemediated }
        if (issues.isNotEmpty() && issues.none { it.needsAction() }) {
            return BatchCycleCloseDecision.Close(
                CloseOpenCycle(
                    windowEnd = now,
                    closeReason = if (hasRemediated) ALL_REMEDIATED_BEFORE_DEADLINE else NO_ACTION,
                    cooldownStartsAt = now.takeIf { hasRemediated },
                    countAsViolation = false,
                ),
            )
        }

        val cappedAt = cycle.windowStart.plusDays(REMEDIATION_MAX_CYCLE_DAYS)
        if (now.isBefore(cappedAt)) {
            return BatchCycleCloseDecision.Keep(BatchCycleKeepReason.REMEDIATION_IN_PROGRESS)
        }
        return BatchCycleCloseDecision.Close(
            CloseOpenCycle(
                windowEnd = cappedAt,
                closeReason = if (hasRemediated) PARTIAL_REMEDIATION else NO_ACTION,
                cooldownStartsAt = cappedAt.takeIf { hasRemediated },
                countAsViolation = false,
            ),
        )
    }
}

private fun MsrpMispricingIssueSnapshot.needsAction(): Boolean = isUnresolved || status == REVIEW_REQUIRED
