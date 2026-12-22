package com.faire.catalogs.pricing_parity.issue_cycle

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.UNDERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.UNDERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.RESOLVED
import com.faire.catalogs.pricing_parity.issue_cycle.BrandPricingIssueCycleRefreshFixtures.NOW
import com.faire.catalogs.pricing_parity.issue_cycle.BrandPricingIssueCycleRefreshFixtures.WINDOW_START
import com.faire.catalogs.pricing_parity.issue_cycle.BrandPricingIssueCycleRefreshFixtures.WSP_AUDIT_TOKEN
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycleRefreshCalculator.decide
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycleRefreshDecision
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class BrandPricingIssueCycleRefreshCalculatorTest {
    @Test
    fun `empty upstream does not write a cycle`() {
        assertThat(decide(BrandPricingIssueCycleRefreshFixtures.input(), NOW)).isEqualTo(BrandPricingIssueCycleRefreshDecision.NoWrite)
    }

    @Test
    fun `brand-facing WSP wins over MSRP mispricing when choosing a program`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                wsp = BrandPricingIssueCycleRefreshFixtures.wsp(),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(isEgregious = true, readyForActionsAt = WINDOW_START),
                ),
            ),
            NOW,
        )

        with(decision as BrandPricingIssueCycleRefreshDecision.OpenCycle) {
            assertThat(program).isEqualTo(WSP_ENFORCEMENT)
            assertThat(sourceAuditToken).isEqualTo(WSP_AUDIT_TOKEN)
        }
    }

    @Test
    fun `closed WSP audit still brand-facing does not block a fresh MSRP pass`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                lastClosedWindowEnd = NOW.minusDays(10),
                lastClosedWspSourceAuditToken = WSP_AUDIT_TOKEN,
                wsp = BrandPricingIssueCycleRefreshFixtures.wsp(),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(isEgregious = true, readyForActionsAt = WINDOW_START),
                ),
            ),
            NOW,
        )

        assertThat((decision as BrandPricingIssueCycleRefreshDecision.OpenCycle).program)
            .isEqualTo(MSRP_ENFORCEMENT)
    }

    @Test
    fun `overprice rows from a closed window fall through to a fresh underprice remediation`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                lastClosedWindowEnd = NOW.minusDays(10),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        isEgregious = false,
                        capturedAt = NOW.minusDays(20),
                        readyForActionsAt = NOW.minusDays(18),
                    ),
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        issueType = UNDERPRICED,
                        isEgregious = false,
                        readyForActionsAt = WINDOW_START,
                    ),
                ),
            ),
            NOW,
        )

        with(decision as BrandPricingIssueCycleRefreshDecision.OpenCycle) {
            assertThat(program).isEqualTo(UNDERPRICE_REMEDIATION)
            assertThat(windowStart).isEqualTo(WINDOW_START)
        }
    }

    @Test
    fun `open cycle is updated when close conditions are not met`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(isEgregious = true, readyForActionsAt = WINDOW_START),
                ),
            ),
            NOW,
        )

        with(decision as BrandPricingIssueCycleRefreshDecision.UpdateOpenCycle) {
            assertThat(countAsViolation).isTrue()
            assertThat(lastIngestion).isEqualTo(WINDOW_START)
        }
    }

    @Test
    fun `count as violation stays true after remediations`() {
        val nonEgregiousResolved = BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
            capturedAt = WINDOW_START.minusDays(1),
            status = RESOLVED,
            isEgregious = false,
            readyForActionsAt = WINDOW_START,
        )
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(countAsViolation = true),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        status = RESOLVED,
                        isEgregious = true,
                        readyForActionsAt = WINDOW_START,
                    ),
                    nonEgregiousResolved,
                    nonEgregiousResolved,
                    nonEgregiousResolved,
                    nonEgregiousResolved,
                ),
            ),
            NOW,
        )

        assertThat((decision as BrandPricingIssueCycleRefreshDecision.CloseOpenCycle).countAsViolation).isTrue()
    }

    @Test
    fun `does not reopen leftover issues from a closed cycle`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                lastClosedWindowEnd = NOW.minusDays(1),
                lastClosedWspSourceAuditToken = "pva_oldaudit000001",
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        capturedAt = NOW.minusDays(20),
                        readyForActionsAt = NOW.minusDays(18),
                    ),
                ),
            ),
            NOW,
        )

        assertThat(decision).isEqualTo(BrandPricingIssueCycleRefreshDecision.NoWrite)
    }

    @Test
    fun `opens a new pass when issues start after the last closed window`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                lastClosedWindowEnd = NOW.minusDays(10),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(isEgregious = true, readyForActionsAt = WINDOW_START),
                ),
            ),
            NOW,
        )

        assertThat((decision as BrandPricingIssueCycleRefreshDecision.OpenCycle).program)
            .isEqualTo(MSRP_ENFORCEMENT)
    }

    @Test
    fun `new pass timestamps ignore leftover issues from the closed window`() {
        val leftoverReadyAt = NOW.minusDays(18)
        val leftoverCapturedAt = NOW.minusDays(20)
        val newReadyAt = WINDOW_START
        val newCapturedAt = WINDOW_START.minusDays(1)
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                lastClosedWindowEnd = NOW.minusDays(10),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        capturedAt = leftoverCapturedAt,
                        isEgregious = true,
                        readyForActionsAt = leftoverReadyAt,
                    ),
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        capturedAt = newCapturedAt,
                        isEgregious = true,
                        readyForActionsAt = newReadyAt,
                    ),
                ),
            ),
            NOW,
        )

        assertThat(decision).isEqualTo(
            BrandPricingIssueCycleRefreshDecision.OpenCycle(
                program = MSRP_ENFORCEMENT,
                windowStart = newReadyAt,
                countAsViolation = true,
                sourceAuditToken = null,
                firstIngestion = newReadyAt,
                lastIngestion = newReadyAt,
                firstCaptureAt = newCapturedAt,
                lastCaptureAt = newCapturedAt,
            ),
        )
    }

    @Test
    fun `captured but not-yet-ready leftover does not start a new pass`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                lastClosedWindowEnd = NOW.minusDays(10),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        capturedAt = NOW.minusDays(20),
                        isEgregious = true,
                        readyForActionsAt = NOW.minusDays(18),
                    ),
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        capturedAt = NOW.minusDays(1),
                        isEgregious = true,
                        readyForActionsAt = null,
                    ),
                ),
            ),
            NOW,
        )

        assertThat(decision).isEqualTo(BrandPricingIssueCycleRefreshDecision.NoWrite)
    }

    @Test
    fun `open cycle ignores mispricing issues from before the last closed window`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(),
                lastClosedWindowEnd = NOW.minusDays(10),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        capturedAt = NOW.minusDays(20),
                        readyForActionsAt = NOW.minusDays(18),
                    ),
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        capturedAt = WINDOW_START.minusDays(1),
                        readyForActionsAt = WINDOW_START,
                    ),
                ),
            ),
            NOW,
        )

        with(decision as BrandPricingIssueCycleRefreshDecision.UpdateOpenCycle) {
            assertThat(firstIngestion).isEqualTo(WINDOW_START)
            assertThat(firstCaptureAt).isEqualTo(WINDOW_START.minusDays(1))
        }
    }
}
