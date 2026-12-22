package com.faire.catalogs.pricing_parity.issue_cycle

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.APPEAL_APPROVED
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.APPEAL_DENIED
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.NO_ACTION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.PARTIAL_DOWNRANK
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.pricing_parity.issue_cycle.BrandPricingIssueCycleRefreshFixtures.DEADLINE
import com.faire.catalogs.pricing_parity.issue_cycle.BrandPricingIssueCycleRefreshFixtures.NOW
import com.faire.catalogs.pricing_parity.issue_cycle.BrandPricingIssueCycleRefreshFixtures.WINDOW_START
import com.faire.catalogs.pricing_parity.issue_cycle.BrandPricingIssueCycleRefreshFixtures.WSP_AUDIT_TOKEN
import com.faire.catalogs.pricing_parity.issue_cycle.service.AppealDecisionSnapshot
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycleRefreshCalculator.decide
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycleRefreshDecision
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val OLD_WSP_AUDIT_TOKEN = "pva_oldaudit000001"
private const val LATER_WSP_AUDIT_TOKEN = "pva_lateraudit00002"

@TagProductArea(ProductArea.PRICING_PARITY)
internal class WholesalePricePassTest {
    @Test
    fun `brand-facing WSP with valid violations opens WSP enforcement`() {
        val decision = decide(BrandPricingIssueCycleRefreshFixtures.input(wsp = BrandPricingIssueCycleRefreshFixtures.wsp()), NOW)

        with(decision as BrandPricingIssueCycleRefreshDecision.OpenCycle) {
            assertThat(program).isEqualTo(WSP_ENFORCEMENT)
            assertThat(sourceAuditToken).isEqualTo(WSP_AUDIT_TOKEN)
        }
    }

    @Test
    fun `WSP audit that is not brand-facing does not open enforcement`() {
        assertThat(
            decide(
                BrandPricingIssueCycleRefreshFixtures.input(wsp = BrandPricingIssueCycleRefreshFixtures.wsp().copy(isBrandFacing = false)),
                NOW,
            ),
        )
            .isEqualTo(BrandPricingIssueCycleRefreshDecision.NoWrite)
    }

    @Test
    fun `WSP audit without valid violation products does not open enforcement`() {
        assertThat(
            decide(
                BrandPricingIssueCycleRefreshFixtures.input(
                    wsp = BrandPricingIssueCycleRefreshFixtures.wsp().copy(violationProductCount = 0),
                ),
                NOW,
            ),
        )
            .isEqualTo(BrandPricingIssueCycleRefreshDecision.NoWrite)
    }

    @Test
    fun `WSP counts as a violation only when violation products exceed 20 percent of the catalog`() {
        val atShare = decide(
            BrandPricingIssueCycleRefreshFixtures.input(wsp = BrandPricingIssueCycleRefreshFixtures.wsp(), catalogProductCount = 10),
            NOW,
        )
        val aboveShare = decide(
            BrandPricingIssueCycleRefreshFixtures.input(wsp = BrandPricingIssueCycleRefreshFixtures.wsp(), catalogProductCount = 9),
            NOW,
        )

        assertThat((atShare as BrandPricingIssueCycleRefreshDecision.OpenCycle).countAsViolation).isFalse()
        assertThat((aboveShare as BrandPricingIssueCycleRefreshDecision.OpenCycle).countAsViolation).isTrue()
    }

    @Test
    fun `opens WSP when the audit token differs from the last closed cycle`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                lastClosedWindowEnd = NOW.minusDays(1),
                lastClosedWspSourceAuditToken = OLD_WSP_AUDIT_TOKEN,
                wsp = BrandPricingIssueCycleRefreshFixtures.wsp(),
            ),
            NOW,
        )

        with(decision as BrandPricingIssueCycleRefreshDecision.OpenCycle) {
            assertThat(program).isEqualTo(WSP_ENFORCEMENT)
            assertThat(sourceAuditToken).isEqualTo(WSP_AUDIT_TOKEN)
        }
    }

    @Test
    fun `does not reopen WSP when the last closed audit token is unchanged`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                lastClosedWindowEnd = NOW.minusDays(1),
                lastClosedWspSourceAuditToken = WSP_AUDIT_TOKEN,
                wsp = BrandPricingIssueCycleRefreshFixtures.wsp(),
            ),
            NOW,
        )

        assertThat(decision).isEqualTo(BrandPricingIssueCycleRefreshDecision.NoWrite)
    }

    @Test
    fun `opens WSP after a non-WSP close when there is no prior WSP cycle`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                lastClosedWindowEnd = NOW.minusDays(1),
                lastClosedWspSourceAuditToken = null,
                wsp = BrandPricingIssueCycleRefreshFixtures.wsp(),
            ),
            NOW,
        )

        assertThat((decision as BrandPricingIssueCycleRefreshDecision.OpenCycle).program)
            .isEqualTo(WSP_ENFORCEMENT)
    }

    @Test
    fun `open WSP cycle ignores a mismatched later audit`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(program = WSP_ENFORCEMENT, sourceAuditToken = WSP_AUDIT_TOKEN),
                wsp = BrandPricingIssueCycleRefreshFixtures.wsp().copy(auditToken = LATER_WSP_AUDIT_TOKEN),
            ),
            NOW,
        )

        assertThat(decision).isEqualTo(BrandPricingIssueCycleRefreshDecision.NoWrite)
    }

    @Test
    fun `open WSP cycle does not update without its source audit snapshot`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(program = WSP_ENFORCEMENT, sourceAuditToken = WSP_AUDIT_TOKEN),
                wsp = null,
            ),
            NOW,
        )

        assertThat(decision).isEqualTo(BrandPricingIssueCycleRefreshDecision.NoWrite)
    }

    @Test
    fun `open WSP cycle is updated when nothing closes`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(program = WSP_ENFORCEMENT, sourceAuditToken = WSP_AUDIT_TOKEN),
                wsp = BrandPricingIssueCycleRefreshFixtures.wsp(),
            ),
            NOW,
        )

        assertThat(decision).isEqualTo(
            BrandPricingIssueCycleRefreshDecision.UpdateOpenCycle(
                countAsViolation = true,
                firstIngestion = WINDOW_START,
                lastIngestion = NOW,
                firstCaptureAt = null,
                lastCaptureAt = null,
            ),
        )
    }

    @Test
    fun `approved WSP appeal closes from the decision date`() {
        val decidedAt = NOW.minusDays(1)
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(program = WSP_ENFORCEMENT, sourceAuditToken = WSP_AUDIT_TOKEN),
                wsp = BrandPricingIssueCycleRefreshFixtures.wsp(
                    appeal = AppealDecisionSnapshot(
                        isOpen = false,
                        approved = true,
                        decidedAt = decidedAt,
                        submittedAt = WINDOW_START,
                    ),
                ),
            ),
            NOW,
        )

        assertThat(decision).isEqualTo(
            BrandPricingIssueCycleRefreshDecision.CloseOpenCycle(
                windowEnd = decidedAt,
                closeReason = APPEAL_APPROVED,
                cooldownStartsAt = decidedAt,
                countAsViolation = true,
            ),
        )
    }

    @Test
    fun `denied WSP appeal closes from the decision date`() {
        val decidedAt = NOW.minusDays(1)
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(program = WSP_ENFORCEMENT, sourceAuditToken = WSP_AUDIT_TOKEN),
                wsp = BrandPricingIssueCycleRefreshFixtures.wsp(
                    appeal = AppealDecisionSnapshot(
                        isOpen = false,
                        approved = false,
                        decidedAt = decidedAt,
                        submittedAt = WINDOW_START,
                    ),
                ),
            ),
            NOW,
        )

        assertThat(decision).isEqualTo(
            BrandPricingIssueCycleRefreshDecision.CloseOpenCycle(
                windowEnd = decidedAt,
                closeReason = APPEAL_DENIED,
                cooldownStartsAt = decidedAt,
                countAsViolation = true,
            ),
        )
    }

    @Test
    fun `open WSP appeal keeps the cycle open past its deadline`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(program = WSP_ENFORCEMENT, sourceAuditToken = WSP_AUDIT_TOKEN),
                wsp = BrandPricingIssueCycleRefreshFixtures.wsp(
                    appeal = AppealDecisionSnapshot(
                        isOpen = true,
                        approved = null,
                        decidedAt = null,
                        submittedAt = WINDOW_START,
                    ),
                ).copy(deadlineAt = NOW.minusDays(1)),
            ),
            NOW,
        )

        assertThat(decision).isInstanceOf(BrandPricingIssueCycleRefreshDecision.UpdateOpenCycle::class.java)
    }

    @Test
    fun `WSP fully remediated before the deadline closes at the deadline`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(program = WSP_ENFORCEMENT, sourceAuditToken = WSP_AUDIT_TOKEN),
                wsp = BrandPricingIssueCycleRefreshFixtures.wsp().copy(remediatedCount = 2, unresolvedCount = 0),
            ),
            NOW,
        )

        assertThat(decision).isEqualTo(
            BrandPricingIssueCycleRefreshDecision.CloseOpenCycle(
                windowEnd = DEADLINE,
                closeReason = ALL_REMEDIATED_BEFORE_DEADLINE,
                cooldownStartsAt = DEADLINE,
                countAsViolation = true,
            ),
        )
    }

    @Test
    fun `WSP past the deadline with unresolved issues closes as partial downrank`() {
        val deadline = NOW.minusDays(1)
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(program = WSP_ENFORCEMENT, sourceAuditToken = WSP_AUDIT_TOKEN),
                wsp = BrandPricingIssueCycleRefreshFixtures.wsp().copy(deadlineAt = deadline),
            ),
            NOW,
        )

        assertThat(decision).isEqualTo(
            BrandPricingIssueCycleRefreshDecision.CloseOpenCycle(
                windowEnd = deadline,
                closeReason = PARTIAL_DOWNRANK,
                cooldownStartsAt = deadline,
                countAsViolation = true,
            ),
        )
    }

    @Test
    fun `WSP without unresolved or remediated violations closes as no action at the deadline`() {
        val deadline = NOW.minusDays(1)
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(program = WSP_ENFORCEMENT, sourceAuditToken = WSP_AUDIT_TOKEN),
                wsp = BrandPricingIssueCycleRefreshFixtures.wsp().copy(
                    deadlineAt = deadline,
                    remediatedCount = 0,
                    unresolvedCount = 0,
                ),
            ),
            NOW,
        )

        assertThat(decision).isEqualTo(
            BrandPricingIssueCycleRefreshDecision.CloseOpenCycle(
                windowEnd = deadline,
                closeReason = NO_ACTION,
                cooldownStartsAt = null,
                countAsViolation = true,
            ),
        )
    }
}
