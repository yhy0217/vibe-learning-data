package com.faire.catalogs.pricing_parity.issue_cycle

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.NO_ACTION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.OVERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.UNDERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.UNDERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.SKIPPED_AUDIT_IN_PROGRESS
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.RESOLVED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.STALE
import com.faire.catalogs.pricing_parity.issue_cycle.BrandPricingIssueCycleRefreshFixtures.NOW
import com.faire.catalogs.pricing_parity.issue_cycle.BrandPricingIssueCycleRefreshFixtures.WINDOW_START
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycleRefreshCalculator.decide
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycleRefreshDecision
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpRemediationPassTest {
    @Test
    fun `non-egregious overprice ready for actions opens overprice remediation`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(isEgregious = false, readyForActionsAt = WINDOW_START),
                ),
            ),
            NOW,
        )

        assertThat(decision).isEqualTo(
            BrandPricingIssueCycleRefreshDecision.OpenCycle(
                program = OVERPRICE_REMEDIATION,
                windowStart = WINDOW_START,
                countAsViolation = false,
                sourceAuditToken = null,
                firstIngestion = WINDOW_START,
                lastIngestion = WINDOW_START,
                firstCaptureAt = WINDOW_START.minusDays(1),
                lastCaptureAt = WINDOW_START.minusDays(1),
            ),
        )
    }

    @Test
    fun `non-egregious underprice ready for actions opens underprice remediation`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        issueType = UNDERPRICED,
                        isEgregious = false,
                        readyForActionsAt = WINDOW_START,
                    ),
                ),
            ),
            NOW,
        )

        assertThat((decision as BrandPricingIssueCycleRefreshDecision.OpenCycle).program)
            .isEqualTo(UNDERPRICE_REMEDIATION)
    }

    @Test
    fun `non-egregious issues without ready for actions do not open a cycle`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        isEgregious = false,
                        status = PENDING,
                        readyForActionsAt = null,
                    ),
                ),
            ),
            NOW,
        )

        assertThat(decision).isEqualTo(BrandPricingIssueCycleRefreshDecision.NoWrite)
    }

    @Test
    fun `window start uses the earliest ingestion of the rows in scope`() {
        val firstReadyAt = WINDOW_START.minusDays(2)
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(isEgregious = false, readyForActionsAt = WINDOW_START),
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        isEgregious = false,
                        capturedAt = firstReadyAt.minusDays(1),
                        readyForActionsAt = firstReadyAt,
                    ),
                ),
            ),
            NOW,
        )

        with(decision as BrandPricingIssueCycleRefreshDecision.OpenCycle) {
            assertThat(windowStart).isEqualTo(firstReadyAt)
            assertThat(firstIngestion).isEqualTo(firstReadyAt)
            assertThat(lastIngestion).isEqualTo(WINDOW_START)
        }
    }

    @Test
    fun `does not reopen leftover remediation rows from a closed cycle`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                lastClosedWindowEnd = NOW.minusDays(10),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        isEgregious = false,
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
    fun `remediated rows close the cycle once none is unresolved`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(program = OVERPRICE_REMEDIATION),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        isEgregious = false,
                        status = RESOLVED,
                        readyForActionsAt = WINDOW_START,
                    ),
                ),
            ),
            NOW,
        )

        assertThat(decision).isEqualTo(
            BrandPricingIssueCycleRefreshDecision.CloseOpenCycle(
                windowEnd = NOW,
                closeReason = ALL_REMEDIATED_BEFORE_DEADLINE,
                cooldownStartsAt = NOW,
                countAsViolation = false,
            ),
        )
    }

    @Test
    fun `terminal rows the brand never acted on close as no action without a cooldown`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(program = OVERPRICE_REMEDIATION),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        isEgregious = false,
                        status = STALE,
                        readyForActionsAt = WINDOW_START,
                    ),
                ),
            ),
            NOW,
        )

        assertThat(decision).isEqualTo(
            BrandPricingIssueCycleRefreshDecision.CloseOpenCycle(
                windowEnd = NOW,
                closeReason = NO_ACTION,
                cooldownStartsAt = null,
                countAsViolation = false,
            ),
        )
    }

    @Test
    fun `unresolved rows keep the remediation cycle open however old they are`() {
        val readyAt = NOW.minusDays(60)
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(program = OVERPRICE_REMEDIATION, windowStart = readyAt),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        isEgregious = false,
                        status = RESOLVED,
                        capturedAt = readyAt.minusDays(1),
                        readyForActionsAt = readyAt,
                    ),
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        isEgregious = false,
                        status = PENDING,
                        capturedAt = readyAt.minusDays(1),
                        readyForActionsAt = readyAt,
                    ),
                ),
            ),
            NOW,
        )

        assertThat(decision).isInstanceOf(BrandPricingIssueCycleRefreshDecision.UpdateOpenCycle::class.java)
    }

    @Test
    fun `rows skipped out of review do not block the remediation close`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(program = OVERPRICE_REMEDIATION),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        isEgregious = false,
                        status = RESOLVED,
                        readyForActionsAt = WINDOW_START,
                    ),
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        isEgregious = false,
                        status = PENDING,
                        reviewStatus = SKIPPED_AUDIT_IN_PROGRESS,
                        readyForActionsAt = WINDOW_START,
                    ),
                ),
            ),
            NOW,
        )

        assertThat(decision).isEqualTo(
            BrandPricingIssueCycleRefreshDecision.CloseOpenCycle(
                windowEnd = NOW,
                closeReason = ALL_REMEDIATED_BEFORE_DEADLINE,
                cooldownStartsAt = NOW,
                countAsViolation = false,
            ),
        )
    }

    @Test
    fun `open remediation cycle with no mispricing snapshot does not write`() {
        assertThat(
            decide(
                BrandPricingIssueCycleRefreshFixtures.input(
                    openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(program = OVERPRICE_REMEDIATION),
                ),
                NOW,
            ),
        )
            .isEqualTo(BrandPricingIssueCycleRefreshDecision.NoWrite)
    }
}
