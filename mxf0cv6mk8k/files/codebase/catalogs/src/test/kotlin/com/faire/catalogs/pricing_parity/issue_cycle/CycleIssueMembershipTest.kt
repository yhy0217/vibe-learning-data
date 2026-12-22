package com.faire.catalogs.pricing_parity.issue_cycle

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
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.BRAND_WEBSITE
import com.faire.catalogs.pricing_parity.issue_cycle.service.CycleIssueMembership
import com.faire.catalogs.pricing_parity.issue_cycle.service.CycleMembershipWindow
import com.faire.catalogs.pricing_parity.issue_cycle.service.MsrpCycleIssueCandidate
import com.faire.catalogs.pricing_parity.issue_cycle.service.MsrpCycleIssueScope
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private val BRAND_TOKEN = Token.generate<BRAND>()
private val WINDOW_START = DateTime.parse("2026-10-01T00:00:00Z")
private val WINDOW_END = DateTime.parse("2026-10-20T00:00:00Z")
private val FIRST_CAPTURE_AT = DateTime.parse("2026-09-28T00:00:00Z")
private val LAST_CAPTURE_AT = DateTime.parse("2026-10-05T00:00:00Z")

@TagProductArea(ProductArea.PRICING_PARITY)
internal class CycleIssueMembershipTest {
    @Test
    fun `a closed cycle with a capture range holds issues captured from its first capture until it closed`() {
        val cycle = cycle(windowEnd = WINDOW_END, firstCaptureAt = FIRST_CAPTURE_AT, lastCaptureAt = LAST_CAPTURE_AT)

        assertThat(CycleIssueMembership.msrpScope(cycle))
            .isEqualTo(MsrpCycleIssueScope.CapturedAt(onOrAfter = FIRST_CAPTURE_AT, onOrBefore = WINDOW_END))
        assertThat(CycleIssueMembership.includes(cycle, issue(capturedAt = FIRST_CAPTURE_AT))).isTrue()
        assertThat(CycleIssueMembership.includes(cycle, issue(capturedAt = LAST_CAPTURE_AT.plusDays(1)))).isTrue()
        assertThat(CycleIssueMembership.includes(cycle, issue(capturedAt = WINDOW_END))).isTrue()
        assertThat(CycleIssueMembership.includes(cycle, issue(capturedAt = FIRST_CAPTURE_AT.minusMillis(1)))).isFalse()
        assertThat(CycleIssueMembership.includes(cycle, issue(capturedAt = WINDOW_END.plusMillis(1)))).isFalse()
    }

    @Test
    fun `a closed cycle whose last capture is after it closed is bounded by the last capture`() {
        val lastCaptureAt = WINDOW_END.plusDays(1)
        val cycle = cycle(windowEnd = WINDOW_END, firstCaptureAt = FIRST_CAPTURE_AT, lastCaptureAt = lastCaptureAt)

        assertThat(CycleIssueMembership.msrpScope(cycle))
            .isEqualTo(MsrpCycleIssueScope.CapturedAt(onOrAfter = FIRST_CAPTURE_AT, onOrBefore = lastCaptureAt))
    }

    @Test
    fun `an open cycle with a capture range has no upper bound`() {
        val cycle = cycle(windowEnd = null, firstCaptureAt = FIRST_CAPTURE_AT, lastCaptureAt = LAST_CAPTURE_AT)

        assertThat(CycleIssueMembership.msrpScope(cycle))
            .isEqualTo(MsrpCycleIssueScope.CapturedAt(onOrAfter = FIRST_CAPTURE_AT, onOrBefore = null))
        assertThat(CycleIssueMembership.includes(cycle, issue(capturedAt = LAST_CAPTURE_AT.plusDays(10)))).isTrue()
    }

    @Test
    fun `a cycle without a capture range falls back to readyForActionsAt within the window`() {
        val cycle = cycle(windowEnd = WINDOW_END, firstCaptureAt = null, lastCaptureAt = null)

        assertThat(CycleIssueMembership.msrpScope(cycle))
            .isEqualTo(MsrpCycleIssueScope.ReadyForActionsAt(onOrAfter = WINDOW_START, onOrBefore = WINDOW_END))
        assertThat(CycleIssueMembership.includes(cycle, issue(readyForActionsAt = WINDOW_START))).isTrue()
        assertThat(CycleIssueMembership.includes(cycle, issue(readyForActionsAt = WINDOW_END))).isTrue()
        assertThat(CycleIssueMembership.includes(cycle, issue(readyForActionsAt = WINDOW_END.plusMillis(1)))).isFalse()
        assertThat(CycleIssueMembership.includes(cycle, issue(readyForActionsAt = null))).isFalse()
    }

    @Test
    fun `an issue must count toward the cycle's program and belong to the cycle's brand`() {
        val amazonCycle = cycle(program = AMAZON_ENFORCEMENT)
        val underpriceCycle = cycle(program = UNDERPRICE_REMEDIATION)

        assertThat(CycleIssueMembership.includes(amazonCycle, issue())).isFalse()
        assertThat(CycleIssueMembership.includes(amazonCycle, issue(source = AMAZON))).isTrue()
        assertThat(CycleIssueMembership.includes(cycle(), issue(source = AMAZON))).isFalse()
        assertThat(CycleIssueMembership.includes(underpriceCycle, issue(issueType = UNDERPRICED, isEgregious = null)))
            .isTrue()
        assertThat(CycleIssueMembership.includes(underpriceCycle, issue(issueType = UNDERPRICED))).isFalse()
        assertThat(CycleIssueMembership.includes(cycle(), issue(brandToken = Token.generate()))).isFalse()
    }

    @Test
    fun `an enforcement cycle holds only egregious issues and a remediation cycle only non-egregious ones`() {
        val amazonCycle = cycle(program = AMAZON_ENFORCEMENT)
        val overpriceCycle = cycle(program = OVERPRICE_REMEDIATION)

        assertThat(CycleIssueMembership.includes(cycle(), issue(isEgregious = false))).isFalse()
        assertThat(CycleIssueMembership.includes(cycle(), issue(isEgregious = null))).isFalse()
        assertThat(CycleIssueMembership.includes(amazonCycle, issue(source = AMAZON, isEgregious = false))).isFalse()
        assertThat(CycleIssueMembership.includes(overpriceCycle, issue(isEgregious = false))).isTrue()
        assertThat(CycleIssueMembership.includes(overpriceCycle, issue(source = AMAZON, isEgregious = false))).isTrue()
        assertThat(CycleIssueMembership.includes(overpriceCycle, issue())).isFalse()
    }

    @Test
    fun `only a WSP cycle has an audit to list violations from`() {
        val auditToken = Token.generate<PRICING_VIOLATION_AUDIT>()

        assertThat(CycleIssueMembership.wspAuditToken(cycle(program = WSP_ENFORCEMENT, sourceAuditToken = auditToken)))
            .isEqualTo(auditToken)
        assertThat(CycleIssueMembership.wspAuditToken(cycle(sourceAuditToken = auditToken))).isNull()
    }

    private fun cycle(
        program: PricingProgram = MSRP_ENFORCEMENT,
        windowEnd: DateTime? = null,
        firstCaptureAt: DateTime? = FIRST_CAPTURE_AT,
        lastCaptureAt: DateTime? = LAST_CAPTURE_AT,
        sourceAuditToken: Token<PRICING_VIOLATION_AUDIT>? = null,
    ): CycleMembershipWindow = CycleMembershipWindow(
        brandToken = BRAND_TOKEN,
        program = program,
        windowStart = WINDOW_START,
        windowEnd = windowEnd,
        firstCaptureAt = firstCaptureAt,
        lastCaptureAt = lastCaptureAt,
        sourceAuditToken = sourceAuditToken,
    )

    private fun issue(
        brandToken: Token<BRAND> = BRAND_TOKEN,
        issueType: ProductUniverseProductOptionPriceIssueType = OVERPRICED,
        source: ProductUniverseProductOptionPriceSource = BRAND_WEBSITE,
        isEgregious: Boolean? = true,
        capturedAt: DateTime = FIRST_CAPTURE_AT,
        readyForActionsAt: DateTime? = WINDOW_START,
    ): MsrpCycleIssueCandidate = MsrpCycleIssueCandidate(
        brandToken = brandToken,
        issueType = issueType,
        source = source,
        isEgregious = isEgregious,
        capturedAt = capturedAt,
        readyForActionsAt = readyForActionsAt,
    )
}
