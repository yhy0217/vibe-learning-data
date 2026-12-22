package com.faire.catalogs.pricing_parity.issue_cycle.service

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.OVERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.UNDERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.OVERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.UNDERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.AMAZON
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.joda.time.DateTime

/** The fields of a brand pricing issue cycle that decide which issues belong to it. */
internal data class CycleMembershipWindow(
    val brandToken: Token<BRAND>,
    val program: PricingProgram,
    val windowStart: DateTime,
    val windowEnd: DateTime?,
    val firstCaptureAt: DateTime?,
    val lastCaptureAt: DateTime?,
    val sourceAuditToken: Token<PRICING_VIOLATION_AUDIT>?,
)

/** The fields of a product universe price issue that decide which cycle it belongs to. */
internal data class MsrpCycleIssueCandidate(
    val brandToken: Token<BRAND>,
    val issueType: ProductUniverseProductOptionPriceIssueType,
    val source: ProductUniverseProductOptionPriceSource,
    val isEgregious: Boolean?,
    val capturedAt: DateTime,
    val readyForActionsAt: DateTime?,
)

/**
 * The kind of product universe price issue an MSRP, Amazon or remediation cycle holds. [isAmazonSource] null
 * allows any source; a null isEgregious on an issue counts as not egregious.
 */
internal data class MsrpCycleIssueFilter(
    val issueType: ProductUniverseProductOptionPriceIssueType,
    val isAmazonSource: Boolean?,
    val isEgregious: Boolean,
) {
    fun matches(issue: MsrpCycleIssueCandidate): Boolean =
        issue.issueType == issueType &&
            (isAmazonSource == null || (issue.source == AMAZON) == isAmazonSource) &&
            (issue.isEgregious == true) == isEgregious
}

/** The time range an MSRP, Amazon or remediation cycle's issues fall in. An unset upper bound is open-ended. */
internal sealed interface MsrpCycleIssueScope {
    val onOrAfter: DateTime
    val onOrBefore: DateTime?

    data class CapturedAt(override val onOrAfter: DateTime, override val onOrBefore: DateTime?) : MsrpCycleIssueScope

    data class ReadyForActionsAt(
        override val onOrAfter: DateTime,
        override val onOrBefore: DateTime?,
    ) : MsrpCycleIssueScope
}

/**
 * Decides which pricing issues belong to a brand pricing issue cycle, because nothing stores that link.
 *
 * An MSRP, Amazon or remediation cycle holds the brand's product universe price issues that match its
 * [MsrpCycleIssueFilter], in every status. Enforcement cycles hold only egregious issues, the ones that decide
 * their close. When the cycle has a capture range, the issue's capturedAt must be on or after
 * [CycleMembershipWindow.firstCaptureAt] and, once the cycle is closed, on or before the later of
 * [CycleMembershipWindow.lastCaptureAt] and [CycleMembershipWindow.windowEnd]; an open cycle has no upper bound.
 * A cycle without a capture range falls back to the issue's readyForActionsAt in
 * [CycleMembershipWindow.windowStart, CycleMembershipWindow.windowEnd].
 *
 * A WSP cycle holds the violations of its source audit, [CycleMembershipWindow.sourceAuditToken].
 */
@TagProductArea(ProductArea.PRICING_PARITY)
internal object CycleIssueMembership {
    fun msrpIssueFilter(program: PricingProgram): MsrpCycleIssueFilter? = when (program) {
        MSRP_ENFORCEMENT -> MsrpCycleIssueFilter(OVERPRICED, isAmazonSource = false, isEgregious = true)
        AMAZON_ENFORCEMENT -> MsrpCycleIssueFilter(OVERPRICED, isAmazonSource = true, isEgregious = true)
        OVERPRICE_REMEDIATION -> MsrpCycleIssueFilter(OVERPRICED, isAmazonSource = null, isEgregious = false)
        UNDERPRICE_REMEDIATION -> MsrpCycleIssueFilter(UNDERPRICED, isAmazonSource = null, isEgregious = false)
        WSP_ENFORCEMENT -> null
    }

    fun msrpScope(cycle: CycleMembershipWindow): MsrpCycleIssueScope {
        val firstCaptureAt = cycle.firstCaptureAt
            ?: return MsrpCycleIssueScope.ReadyForActionsAt(onOrAfter = cycle.windowStart, onOrBefore = cycle.windowEnd)
        return MsrpCycleIssueScope.CapturedAt(
            onOrAfter = firstCaptureAt,
            onOrBefore = cycle.windowEnd?.let { windowEnd ->
                cycle.lastCaptureAt?.takeIf { it.isAfter(windowEnd) } ?: windowEnd
            },
        )
    }

    fun includes(cycle: CycleMembershipWindow, issue: MsrpCycleIssueCandidate): Boolean {
        if (issue.brandToken != cycle.brandToken) return false
        if (msrpIssueFilter(cycle.program)?.matches(issue) != true) return false

        val scope = msrpScope(cycle)
        val time = when (scope) {
            is MsrpCycleIssueScope.CapturedAt -> issue.capturedAt
            is MsrpCycleIssueScope.ReadyForActionsAt -> issue.readyForActionsAt ?: return false
        }
        val onOrBefore = scope.onOrBefore
        return !time.isBefore(scope.onOrAfter) && (onOrBefore == null || !time.isAfter(onOrBefore))
    }

    fun wspAuditToken(cycle: CycleMembershipWindow): Token<PRICING_VIOLATION_AUDIT>? =
        cycle.sourceAuditToken.takeIf { cycle.program == WSP_ENFORCEMENT }
}
