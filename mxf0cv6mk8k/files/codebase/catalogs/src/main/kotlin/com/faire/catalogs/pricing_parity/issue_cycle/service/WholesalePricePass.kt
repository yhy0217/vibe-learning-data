package com.faire.catalogs.pricing_parity.issue_cycle.service

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.APPEAL_APPROVED
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.APPEAL_DENIED
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycleRefreshDecision.CloseOpenCycle
import com.faire.catalogs.pricing_parity.issue_cycle.service.MispricingCycleResolver.determineCloseDetails
import com.faire.catalogs.pricing_parity.issue_cycle.service.MispricingCycleResolver.exceedsViolationPercentThreshold
import org.joda.time.DateTime

/**
 * WSP enforcement, bound to one pricing violation audit. Opens when the audit is brand-facing with
 * valid violations and differs from the last closed WSP cycle. Counts as a violation when the distinct
 * products with valid violations exceed the catalog percent threshold. An appeal decision closes at
 * decidedAt as [APPEAL_APPROVED] or [APPEAL_DENIED]; otherwise the audit deadline closes with downrank.
 */
internal class WholesalePricePass(
    private val audit: WholesalePriceAuditSnapshot,
    private val catalogProductCount: Int,
) : ProgramPass {
    override val program: PricingProgram = WSP_ENFORCEMENT

    override val timestamps: CycleTimestamps = CycleTimestamps(
        windowStart = audit.brandOutreachSentAt ?: audit.createdAt,
        sourceAuditToken = audit.auditToken,
        firstIngestion = audit.firstIngestion,
        lastIngestion = audit.lastIngestion,
        firstCaptureAt = null,
        lastCaptureAt = null,
    )

    override fun isNewPass(history: CycleHistorySnapshot): Boolean {
        return audit.isBrandFacing &&
            audit.violationProductCount > 0 &&
            audit.auditToken != history.lastClosedWspSourceAuditToken
    }

    override fun countsAsViolation(): Boolean {
        return exceedsViolationPercentThreshold(
            issueProductCount = audit.violationProductCount,
            catalogProductCount = catalogProductCount,
        )
    }

    override fun hasAppealHold(windowStart: DateTime): Boolean = audit.appeal?.isOpen == true

    override fun buildCloseDecision(
        windowStart: DateTime,
        now: DateTime,
        countAsViolation: Boolean,
    ): CloseOpenCycle? {
        val decidedAt = audit.appeal?.decidedAt
        val approved = audit.appeal?.approved
        if (decidedAt != null && approved != null) {
            return CloseOpenCycle(
                windowEnd = decidedAt,
                closeReason = if (approved) APPEAL_APPROVED else APPEAL_DENIED,
                cooldownStartsAt = decidedAt,
                countAsViolation = countAsViolation,
            )
        }

        return determineCloseDetails(
            hasUnresolved = audit.unresolvedCount > 0,
            hasRemediated = audit.remediatedCount > 0,
            lastRemediatedAt = audit.lastRemediatedAt,
            deadline = audit.deadlineAt,
            now = now,
            downrankAtDeadline = true,
            countAsViolation = countAsViolation,
        )
    }
}
