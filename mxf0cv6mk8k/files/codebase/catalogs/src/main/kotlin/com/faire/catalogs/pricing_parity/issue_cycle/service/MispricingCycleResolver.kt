package com.faire.catalogs.pricing_parity.issue_cycle.service

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.NO_ACTION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.PARTIAL_DOWNRANK
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.POST_DEADLINE_REMEDIATE
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.RESOLVED
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycleRefreshDecision.CloseOpenCycle
import org.joda.time.DateTime

/**
 * Pure rules shared by the pricing program passes. The `issues*` functions select the mispricing rows a pass is
 * judged on, [exceedsViolationPercentThreshold] is the strict 20%-of-catalog rule behind
 * `countAsViolation`, and [determineCloseDetails] is the remediations-and-deadline table that turns a
 * pass's state into a [CloseOpenCycle], or null to leave the cycle open.
 */
internal object MispricingCycleResolver {
    const val VIOLATION_SHARE_PERCENT = 20

    fun issuesAfterLastClose(
        issues: List<MsrpMispricingIssueSnapshot>,
        lastClosedWindowEnd: DateTime?,
    ): List<MsrpMispricingIssueSnapshot> {
        val closedAt = lastClosedWindowEnd ?: return issues
        return issues.filter { it.passStartedAt.isAfter(closedAt) }
    }

    fun issuesForProgram(
        issues: List<MsrpMispricingIssueSnapshot>,
        program: PricingProgram,
    ): List<MsrpMispricingIssueSnapshot> {
        return issues.filter { program in MsrpIssueProgramResolver.programsFor(it) }
    }

    fun countsAsEnforcementViolation(
        issues: List<MsrpMispricingIssueSnapshot>,
        catalogProductCount: Int,
    ): Boolean = exceedsViolationPercentThreshold(
        issueProductCount = enforcementViolationProductCount(issues),
        catalogProductCount = catalogProductCount,
    )

    fun enforcementViolationProductCount(issues: List<MsrpMispricingIssueSnapshot>): Int = issues.asSequence()
        .filter { it.isEgregious && it.isBrandFacing && (it.isUnresolved || it.status == RESOLVED) }
        .distinctBy { it.productToken }
        .count()

    fun lastRemediatedAt(issues: List<MsrpMispricingIssueSnapshot>): DateTime? {
        val remediated = issues.filter { it.isRemediated }
        if (remediated.any { it.statusChangedAt == null }) return null

        return remediated.mapNotNull { it.statusChangedAt }.maxOrNull()
    }

    fun exceedsViolationPercentThreshold(issueProductCount: Int, catalogProductCount: Int): Boolean {
        if (catalogProductCount <= 0) return false

        return (issueProductCount.toDouble() / catalogProductCount) * 100 > VIOLATION_SHARE_PERCENT
    }

    /**
     * Close details for remediations or a reached deadline. Appeals are decided by the pass.
     *
     * Fully remediated cycles close even with no deadline or before it, so that check runs first.
     * Otherwise a missing or future deadline leaves the cycle open; at or after [deadline] the cycle
     * always closes ([PARTIAL_DOWNRANK] or [NO_ACTION]).
     */
    fun determineCloseDetails(
        hasUnresolved: Boolean,
        hasRemediated: Boolean,
        lastRemediatedAt: DateTime?,
        deadline: DateTime?,
        now: DateTime,
        downrankAtDeadline: Boolean,
        countAsViolation: Boolean,
    ): CloseOpenCycle? {
        if (!hasUnresolved && hasRemediated) {
            val remediatedAt = lastRemediatedAt ?: now
            return if (deadline == null || !remediatedAt.isAfter(deadline)) {
                CloseOpenCycle(
                    windowEnd = deadline ?: now,
                    closeReason = ALL_REMEDIATED_BEFORE_DEADLINE,
                    cooldownStartsAt = deadline ?: now,
                    countAsViolation = countAsViolation,
                )
            } else {
                CloseOpenCycle(
                    windowEnd = remediatedAt,
                    closeReason = POST_DEADLINE_REMEDIATE,
                    cooldownStartsAt = null,
                    countAsViolation = countAsViolation,
                )
            }
        }
        if (deadline == null || now.isBefore(deadline)) return null

        return if (hasUnresolved && downrankAtDeadline) {
            CloseOpenCycle(
                windowEnd = deadline,
                closeReason = PARTIAL_DOWNRANK,
                cooldownStartsAt = deadline,
                countAsViolation = countAsViolation,
            )
        } else {
            CloseOpenCycle(
                windowEnd = deadline,
                closeReason = NO_ACTION,
                cooldownStartsAt = null,
                countAsViolation = countAsViolation,
            )
        }
    }
}
