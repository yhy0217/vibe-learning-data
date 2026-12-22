package com.faire.catalogs.pricing_parity.issue_cycle.service

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import org.joda.time.DateTime

/**
 * Decision about what operation to do after a pricing issue cycle refresh triggered.
 */
internal sealed interface BrandPricingIssueCycleRefreshDecision {
    /** The cycles are good as it is, nothing to do. */
    data object NoWrite : BrandPricingIssueCycleRefreshDecision

    /** No open row; start a program window. */
    data class OpenCycle(
        val program: PricingProgram,
        val windowStart: DateTime,
        val countAsViolation: Boolean,
        val sourceAuditToken: String?,
        val firstIngestion: DateTime?,
        val lastIngestion: DateTime?,
        val firstCaptureAt: DateTime?,
        val lastCaptureAt: DateTime?,
    ) : BrandPricingIssueCycleRefreshDecision

    /** Keep the open row; refresh timestamps and countAsViolation. */
    data class UpdateOpenCycle(
        val countAsViolation: Boolean,
        val firstIngestion: DateTime?,
        val lastIngestion: DateTime,
        val firstCaptureAt: DateTime?,
        val lastCaptureAt: DateTime?,
    ) : BrandPricingIssueCycleRefreshDecision

    /** End the open row. Do not open a replacement in the same refresh. */
    data class CloseOpenCycle(
        val windowEnd: DateTime,
        val closeReason: BrandPricingIssueCycleCloseReason,
        val cooldownStartsAt: DateTime?,
        val countAsViolation: Boolean,
    ) : BrandPricingIssueCycleRefreshDecision
}
