package com.faire.catalogs.pricing_parity.brand_admin.service

import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.APPEALED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.INVALID
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.REJECTED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.RESOLVED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.STALE
import com.faire.catalogs.pricing_parity.issue_cycle.service.MsrpEnforcementPass
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.pricing_parity.ResolutionType
import com.faire.proto.pricing_parity.ViolationState
import com.faire.proto.pricing_parity.admin.CycleIssueStatusEnum.CycleIssueStatus

internal data class ResolvedCycleIssueStatus(
    val status: CycleIssueStatus,
    val isOpen: Boolean,
)

/**
 * Maps MSRP price issue statuses and WSP violation states onto the admin tab's one status scheme.
 *
 * An MSRP issue is open only while PENDING or APPEALED, as in [MsrpEnforcementPass]. A WSP violation is open while it
 * is not RESOLVED and was not resolved by an appeal, as the WSP cycle counts unresolved violations.
 */
@TagProductArea(ProductArea.PRICING_PARITY)
internal object CycleIssueStatusResolver {
    fun forMsrp(status: ProductUniverseProductOptionPriceStatus): ResolvedCycleIssueStatus = when (status) {
        PENDING -> ResolvedCycleIssueStatus(CycleIssueStatus.ACTION_REQUIRED, isOpen = true)
        APPEALED -> ResolvedCycleIssueStatus(CycleIssueStatus.APPEALED, isOpen = true)
        REVIEW_REQUIRED -> ResolvedCycleIssueStatus(CycleIssueStatus.IN_REVIEW, isOpen = false)
        RESOLVED -> ResolvedCycleIssueStatus(CycleIssueStatus.RESOLVED, isOpen = false)
        REJECTED, INVALID -> ResolvedCycleIssueStatus(CycleIssueStatus.DISMISSED, isOpen = false)
        STALE -> ResolvedCycleIssueStatus(CycleIssueStatus.STALE, isOpen = false)
    }

    fun forWsp(violationState: ViolationState, resolutionType: ResolutionType?): ResolvedCycleIssueStatus {
        val status = when (violationState) {
            ViolationState.NEEDS_REVIEW -> CycleIssueStatus.ACTION_REQUIRED
            ViolationState.IN_REVIEW -> CycleIssueStatus.IN_REVIEW
            ViolationState.DELISTED -> CycleIssueStatus.DELISTED
            ViolationState.RESOLVED -> CycleIssueStatus.RESOLVED
            ViolationState.VIOLATION_STATE_UNKNOWN -> CycleIssueStatus.CYCLE_ISSUE_STATUS_UNKNOWN
        }
        val isOpen = violationState != ViolationState.RESOLVED && resolutionType != ResolutionType.APPEALED
        return ResolvedCycleIssueStatus(status, isOpen)
    }
}
