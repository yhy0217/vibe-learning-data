package com.faire.catalogs.pricing_parity.issue_cycle.service

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.NO_ACTION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycleRefreshDecision.CloseOpenCycle
import org.joda.time.DateTime

/**
 * Remediation for non-egregious mispricing, one program per issue type: overprice and underprice. A cycle
 * opens once such a row is ready for brands and closes once none of its rows is unresolved. There is no
 * appeal path, no deadline and no downrank: a brand keeps the cycle open until it acts on every row.
 */
internal class MsrpRemediationPass(
    override val program: PricingProgram,
    private val issues: List<MsrpMispricingIssueSnapshot>,
) : ProgramPass {
    private val remediationIssues = issues.filter { it.isRemediationIssue() }
    private val ingestions = remediationIssues.mapNotNull { it.readyForActionsAt }

    override val timestamps: CycleTimestamps = CycleTimestamps(
        windowStart = ingestions.minOrNull(),
        sourceAuditToken = null,
        firstIngestion = ingestions.minOrNull(),
        lastIngestion = ingestions.maxOrNull(),
        firstCaptureAt = remediationIssues.minOfOrNull { it.capturedAt },
        lastCaptureAt = remediationIssues.maxOfOrNull { it.capturedAt },
    )

    override fun isNewPass(history: CycleHistorySnapshot): Boolean {
        val lastClosedWindowEnd = history.lastClosedWindowEnd
        return ingestions.any { lastClosedWindowEnd == null || it.isAfter(lastClosedWindowEnd) }
    }

    override fun countsAsViolation(): Boolean = false

    override fun hasAppealHold(windowStart: DateTime): Boolean = false

    override fun buildCloseDecision(
        windowStart: DateTime,
        now: DateTime,
        countAsViolation: Boolean,
    ): CloseOpenCycle? {
        if (remediationIssues.isEmpty() || remediationIssues.any { it.isUnresolved }) return null

        val hasRemediated = remediationIssues.any { it.isRemediated }
        return CloseOpenCycle(
            windowEnd = now,
            closeReason = if (hasRemediated) ALL_REMEDIATED_BEFORE_DEADLINE else NO_ACTION,
            cooldownStartsAt = now.takeIf { hasRemediated },
            countAsViolation = countAsViolation,
        )
    }
}

private fun MsrpMispricingIssueSnapshot.isRemediationIssue(): Boolean =
    isBrandFacing && readyForActionsAt != null
