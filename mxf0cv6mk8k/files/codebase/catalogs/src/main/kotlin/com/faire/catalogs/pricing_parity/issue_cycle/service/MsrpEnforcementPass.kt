package com.faire.catalogs.pricing_parity.issue_cycle.service

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.APPEAL_APPROVED
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycleRefreshDecision.CloseOpenCycle
import com.faire.catalogs.pricing_parity.issue_cycle.service.MispricingCycleResolver.determineCloseDetails
import org.joda.time.DateTime

/**
 * Enforcement against brands overpricing elsewhere, one program per source: MSRP for everything but Amazon.
 * A cycle opens once an egregious overpriced product is ready for enforcement, and closes when the brand
 * fixes its prices, wins an appeal, or runs out of time and gets downranked. [storedDeadlineAt] is the open
 * cycle's action_deadline_at. It is null for candidate passes, for open cycles without a stamped deadline, and
 * when stored deadline reads are off; the close then falls back to the latest ingestion plus the resolution window.
 */
internal class MsrpEnforcementPass(
    override val program: PricingProgram,
    private val issues: List<MsrpMispricingIssueSnapshot>,
    private val appeal: AppealDecisionSnapshot?,
    private val sourceAuditToken: String?,
    private val resolutionDeadlineDays: Int,
    private val storedDeadlineAt: DateTime?,
    private val catalogProductCount: Int,
) : ProgramPass {
    private val enforcementIssues = issues.filter { it.isEnforcementIssue() }
    private val ingestions = enforcementIssues.mapNotNull { it.readyForActionsAt }

    override val timestamps: CycleTimestamps = CycleTimestamps(
        windowStart = ingestions.minOrNull(),
        sourceAuditToken = sourceAuditToken,
        firstIngestion = ingestions.minOrNull(),
        lastIngestion = ingestions.maxOrNull(),
        firstCaptureAt = enforcementIssues.minOfOrNull { it.capturedAt },
        lastCaptureAt = enforcementIssues.maxOfOrNull { it.capturedAt },
    )

    override fun isNewPass(history: CycleHistorySnapshot): Boolean {
        val lastClosedWindowEnd = history.lastClosedWindowEnd
        return ingestions.any { lastClosedWindowEnd == null || it.isAfter(lastClosedWindowEnd) }
    }

    override fun countsAsViolation(): Boolean =
        MispricingCycleResolver.countsAsEnforcementViolation(issues, catalogProductCount)

    override fun hasAppealHold(windowStart: DateTime): Boolean {
        val openAppeal = appeal?.takeIf { it.isOpen } ?: return false
        return openAppeal.isInCycle(windowStart)
    }

    override fun buildCloseDecision(
        windowStart: DateTime,
        now: DateTime,
        countAsViolation: Boolean,
    ): CloseOpenCycle? {
        val hasUnresolved = issues.any { it.isUnresolved }
        val approvedAt = approvedAppealDecidedAt(windowStart)
        if (approvedAt != null && !hasUnresolved) {
            return CloseOpenCycle(
                windowEnd = approvedAt,
                closeReason = APPEAL_APPROVED,
                cooldownStartsAt = approvedAt,
                countAsViolation = false,
            )
        }

        return determineCloseDetails(
            hasUnresolved = hasUnresolved,
            hasRemediated = issues.any { it.isRemediated },
            lastRemediatedAt = MispricingCycleResolver.lastRemediatedAt(issues),
            deadline = closeDeadline(),
            now = now,
            downrankAtDeadline = true,
            countAsViolation = countAsViolation,
        )
    }

    private fun closeDeadline(): DateTime? =
        storedDeadlineAt ?: ingestions.maxOfOrNull { it.plusDays(resolutionDeadlineDays) }

    private fun approvedAppealDecidedAt(windowStart: DateTime): DateTime? {
        val inCycleAppeal = appeal?.takeIf { it.isInCycle(windowStart) && it.approved == true }
        return inCycleAppeal?.decidedAt
    }
}

private fun MsrpMispricingIssueSnapshot.isEnforcementIssue(): Boolean =
    isBrandFacing && isEgregious && readyForActionsAt != null
