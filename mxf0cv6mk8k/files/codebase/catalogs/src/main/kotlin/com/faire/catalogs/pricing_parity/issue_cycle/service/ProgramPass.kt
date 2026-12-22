package com.faire.catalogs.pricing_parity.issue_cycle.service

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycleRefreshDecision.CloseOpenCycle
import org.joda.time.DateTime

/**
 * One program's run over a brand's pricing issues. A pass is built the same way for a new cycle and for
 * an open one, so the rows in scope, the anchor and the close rules cannot drift between the two paths.
 * Implementations own every program-specific rule: [WholesalePricePass], [MsrpEnforcementPass], [MsrpRemediationPass].
 */
internal sealed interface ProgramPass {
    val program: PricingProgram

    val timestamps: CycleTimestamps

    fun isNewPass(history: CycleHistorySnapshot): Boolean

    fun countsAsViolation(): Boolean

    /** Returns whether an appeal requires this cycle to remain open. */
    fun hasAppealHold(windowStart: DateTime): Boolean

    fun buildCloseDecision(
        windowStart: DateTime,
        now: DateTime,
        countAsViolation: Boolean,
    ): CloseOpenCycle?
}

internal data class CycleTimestamps(
    val windowStart: DateTime?,
    val sourceAuditToken: String?,
    val firstIngestion: DateTime?,
    val lastIngestion: DateTime?,
    val firstCaptureAt: DateTime?,
    val lastCaptureAt: DateTime?,
)
