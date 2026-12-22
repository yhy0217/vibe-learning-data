package com.faire.catalogs.pricing_parity.issue_cycle

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.APPEAL_APPROVED
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.APPEAL_DENIED
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.NO_ACTION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.NO_VIOLATIONS
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.PARTIAL_DOWNRANK
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.PARTIAL_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.POST_DEADLINE_REMEDIATE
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
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.APPEALED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.INVALID
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.REJECTED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.RESOLVED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.STALE
import com.faire.catalogs.pricing_parity.issue_cycle.BrandPricingIssueCycleRefreshFixtures.DEADLINE
import com.faire.catalogs.pricing_parity.issue_cycle.BrandPricingIssueCycleRefreshFixtures.NOW
import com.faire.catalogs.pricing_parity.issue_cycle.BrandPricingIssueCycleRefreshFixtures.WINDOW_START
import com.faire.catalogs.pricing_parity.issue_cycle.service.AppealDecisionSnapshot
import com.faire.catalogs.pricing_parity.issue_cycle.service.BatchCycleCloseCalculator
import com.faire.catalogs.pricing_parity.issue_cycle.service.BatchCycleCloseDecision
import com.faire.catalogs.pricing_parity.issue_cycle.service.BatchCycleCloseInput
import com.faire.catalogs.pricing_parity.issue_cycle.service.BatchCycleKeepReason
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycleRefreshDecision.CloseOpenCycle
import com.faire.catalogs.pricing_parity.issue_cycle.service.MsrpMispricingIssueSnapshot
import com.faire.catalogs.pricing_parity.issue_cycle.service.OpenBatchCycleSnapshot
import com.faire.catalogs.pricing_parity.issue_cycle.service.WholesalePriceAuditSnapshot
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private val FIRST_CAPTURE_AT: DateTime = WINDOW_START.minusDays(1)
private val BLOCK_EXPIRES_AT: DateTime = WINDOW_START.plusDays(14)
private val PAST_DEADLINE: DateTime = NOW.minusDays(1)
private const val NO_STRIKE_CATALOG_PRODUCT_COUNT = 100
private const val STRIKE_CATALOG_PRODUCT_COUNT = 2
private const val TWO_PRODUCT_STRIKE_CATALOG_PRODUCT_COUNT = 6

@TagProductArea(ProductArea.PRICING_PARITY)
internal class BatchCycleCloseCalculatorTest {
    @Test
    fun `rows of other programs do not keep an enforcement cycle open`() {
        val decision = decide(
            cycle = cycle(),
            issues = listOf(
                issue(status = RESOLVED),
                issue(issueType = UNDERPRICED, isEgregious = false, status = PENDING),
            ),
        )

        assertThat(decision).isEqualTo(
            close(windowEnd = DEADLINE, closeReason = ALL_REMEDIATED_BEFORE_DEADLINE, cooldownStartsAt = DEADLINE),
        )
    }

    @Test
    fun `non-egregious overpriced rows do not keep an enforcement cycle open or count toward the strike`() {
        val decision = decide(
            cycle = cycle(),
            issues = listOf(
                issue(status = RESOLVED),
                issue(isEgregious = false, status = PENDING),
            ),
            catalogProductCount = TWO_PRODUCT_STRIKE_CATALOG_PRODUCT_COUNT,
        )

        assertThat(decision).isEqualTo(
            close(windowEnd = DEADLINE, closeReason = ALL_REMEDIATED_BEFORE_DEADLINE, cooldownStartsAt = DEADLINE),
        )
    }

    @Test
    fun `ops rejecting every egregious row closes as no violations with non-egregious rows still pending`() {
        val decision = decide(
            cycle = cycle(actionDeadlineAt = null),
            issues = listOf(
                issue(status = INVALID, readyForActionsAt = null),
                issue(isEgregious = false, status = PENDING),
            ),
        )

        assertThat(decision).isEqualTo(close(windowEnd = NOW, closeReason = NO_VIOLATIONS, cooldownStartsAt = null))
    }

    @Test
    fun `WSP cycles without an audit snapshot are kept as unsupported`() {
        val decision = decide(cycle = cycle(program = WSP_ENFORCEMENT), issues = listOf())

        assertThat(decision).isEqualTo(BatchCycleCloseDecision.Keep(BatchCycleKeepReason.UNSUPPORTED_PROGRAM))
    }

    @Test
    fun `open WSP appeal keeps the cycle open past the deadline`() {
        val decision = decide(
            cycle = cycle(program = WSP_ENFORCEMENT, actionDeadlineAt = PAST_DEADLINE),
            issues = listOf(),
            wsp = wsp(
                appeal = AppealDecisionSnapshot(
                    isOpen = true,
                    approved = null,
                    decidedAt = null,
                    submittedAt = WINDOW_START,
                ),
            ),
        )

        assertThat(decision).isEqualTo(BatchCycleCloseDecision.Keep(BatchCycleKeepReason.APPEAL_OPEN))
    }

    @Test
    fun `approved WSP appeal with nothing unresolved closes at the decision without a strike`() {
        val decidedAt = NOW.minusDays(2)
        val decision = decide(
            cycle = cycle(program = WSP_ENFORCEMENT, countAsViolation = true),
            issues = listOf(),
            catalogProductCount = STRIKE_CATALOG_PRODUCT_COUNT,
            wsp = wsp(
                violationProductCount = 2,
                remediatedCount = 2,
                unresolvedCount = 0,
                appeal = AppealDecisionSnapshot(
                    isOpen = false,
                    approved = true,
                    decidedAt = decidedAt,
                    submittedAt = WINDOW_START,
                ),
            ),
        )

        assertThat(decision).isEqualTo(
            close(windowEnd = decidedAt, closeReason = APPEAL_APPROVED, cooldownStartsAt = decidedAt),
        )
    }

    @Test
    fun `partially approved WSP appeal closes as denied at the decision and keeps the strike rule`() {
        val decidedAt = NOW.minusDays(2)
        val decision = decide(
            cycle = cycle(program = WSP_ENFORCEMENT),
            issues = listOf(),
            catalogProductCount = STRIKE_CATALOG_PRODUCT_COUNT,
            wsp = wsp(
                violationProductCount = 2,
                remediatedCount = 1,
                unresolvedCount = 1,
                appeal = AppealDecisionSnapshot(
                    isOpen = false,
                    approved = true,
                    decidedAt = decidedAt,
                    submittedAt = WINDOW_START,
                ),
            ),
        )

        assertThat(decision).isEqualTo(
            close(
                windowEnd = decidedAt,
                closeReason = APPEAL_DENIED,
                cooldownStartsAt = decidedAt,
                countAsViolation = true,
            ),
        )
    }

    @Test
    fun `denied WSP appeal before the deadline closes at the decision`() {
        val decidedAt = NOW.minusDays(2)
        val decision = decide(
            cycle = cycle(program = WSP_ENFORCEMENT, actionDeadlineAt = DEADLINE),
            issues = listOf(),
            wsp = wsp(
                appeal = AppealDecisionSnapshot(
                    isOpen = false,
                    approved = false,
                    decidedAt = decidedAt,
                    submittedAt = WINDOW_START,
                ),
            ),
        )

        assertThat(decision).isEqualTo(
            close(windowEnd = decidedAt, closeReason = APPEAL_DENIED, cooldownStartsAt = decidedAt),
        )
    }

    @Test
    fun `WSP audit with nothing unresolved or remediated closes as no violations after outreach`() {
        val decision = decide(
            cycle = cycle(program = WSP_ENFORCEMENT, countAsViolation = true),
            issues = listOf(),
            wsp = wsp(violationProductCount = 0, remediatedCount = 0, unresolvedCount = 0),
        )

        assertThat(decision).isEqualTo(close(windowEnd = NOW, closeReason = NO_VIOLATIONS, cooldownStartsAt = null))
    }

    @Test
    fun `WSP audit deadline alone is enough to close as no violations`() {
        val decision = decide(
            cycle = cycle(program = WSP_ENFORCEMENT, actionDeadlineAt = null),
            issues = listOf(),
            wsp = wsp(violationProductCount = 0, remediatedCount = 0, unresolvedCount = 0),
        )

        assertThat(decision).isEqualTo(close(windowEnd = NOW, closeReason = NO_VIOLATIONS, cooldownStartsAt = null))
    }

    @Test
    fun `WSP cycle deadline alone is enough to close as no violations`() {
        val decision = decide(
            cycle = cycle(program = WSP_ENFORCEMENT, actionDeadlineAt = DEADLINE),
            issues = listOf(),
            wsp = wsp(deadlineAt = null, violationProductCount = 0, remediatedCount = 0, unresolvedCount = 0),
        )

        assertThat(decision).isEqualTo(close(windowEnd = NOW, closeReason = NO_VIOLATIONS, cooldownStartsAt = null))
    }

    @Test
    fun `WSP audit with nothing unresolved or remediated waits for outreach when there is no deadline`() {
        val decision = decide(
            cycle = cycle(program = WSP_ENFORCEMENT, actionDeadlineAt = null),
            issues = listOf(),
            now = BLOCK_EXPIRES_AT.minusSeconds(1),
            wsp = wsp(deadlineAt = null, violationProductCount = 0, remediatedCount = 0, unresolvedCount = 0),
        )

        assertThat(decision).isEqualTo(BatchCycleCloseDecision.Keep(BatchCycleKeepReason.AWAITING_OUTREACH))
    }

    @Test
    fun `WSP cycle without a deadline waits for outreach until the open-cycle block expires`() {
        val decision = decide(
            cycle = cycle(program = WSP_ENFORCEMENT, actionDeadlineAt = null),
            issues = listOf(),
            now = BLOCK_EXPIRES_AT.minusSeconds(1),
            wsp = wsp(deadlineAt = null),
        )

        assertThat(decision).isEqualTo(BatchCycleCloseDecision.Keep(BatchCycleKeepReason.AWAITING_OUTREACH))
    }

    @Test
    fun `WSP cycle without a deadline is stuck in review once the open-cycle block expires`() {
        val decision = decide(
            cycle = cycle(program = WSP_ENFORCEMENT, actionDeadlineAt = null),
            issues = listOf(),
            now = BLOCK_EXPIRES_AT,
            wsp = wsp(deadlineAt = null),
        )

        assertThat(decision).isEqualTo(BatchCycleCloseDecision.StuckInReview)
    }

    @Test
    fun `WSP everything fixed before the deadline closes with the cooldown from the deadline`() {
        val decision = decide(
            cycle = cycle(program = WSP_ENFORCEMENT),
            issues = listOf(),
            wsp = wsp(remediatedCount = 2, unresolvedCount = 0),
        )

        assertThat(decision).isEqualTo(
            close(windowEnd = DEADLINE, closeReason = ALL_REMEDIATED_BEFORE_DEADLINE, cooldownStartsAt = DEADLINE),
        )
    }

    @Test
    fun `WSP unresolved rows at the deadline close as partial downrank with the cooldown from the deadline`() {
        val decision = decide(
            cycle = cycle(program = WSP_ENFORCEMENT, actionDeadlineAt = PAST_DEADLINE),
            issues = listOf(),
            catalogProductCount = NO_STRIKE_CATALOG_PRODUCT_COUNT,
            wsp = wsp(deadlineAt = PAST_DEADLINE, remediatedCount = 1, unresolvedCount = 1),
        )

        assertThat(decision).isEqualTo(
            close(windowEnd = PAST_DEADLINE, closeReason = PARTIAL_DOWNRANK, cooldownStartsAt = PAST_DEADLINE),
        )
    }

    @Test
    fun `WSP everything fixed after the deadline closes as post deadline remediation without a cooldown`() {
        val decision = decide(
            cycle = cycle(program = WSP_ENFORCEMENT, actionDeadlineAt = PAST_DEADLINE),
            issues = listOf(),
            wsp = wsp(deadlineAt = PAST_DEADLINE, remediatedCount = 2, unresolvedCount = 0),
        )

        assertThat(decision).isEqualTo(
            close(windowEnd = NOW, closeReason = POST_DEADLINE_REMEDIATE, cooldownStartsAt = null),
        )
    }

    @Test
    fun `WSP everything fixed before the deadline and evaluated after it closes with the cooldown from the deadline`() {
        val decision = decide(
            cycle = cycle(program = WSP_ENFORCEMENT, actionDeadlineAt = PAST_DEADLINE),
            issues = listOf(),
            wsp = wsp(
                deadlineAt = PAST_DEADLINE,
                remediatedCount = 2,
                unresolvedCount = 0,
                lastRemediatedAt = PAST_DEADLINE.minusHours(3),
            ),
        )

        assertThat(decision).isEqualTo(
            close(
                windowEnd = PAST_DEADLINE,
                closeReason = ALL_REMEDIATED_BEFORE_DEADLINE,
                cooldownStartsAt = PAST_DEADLINE,
            ),
        )
    }

    @Test
    fun `WSP last fix after the deadline closes at the last fix without a cooldown`() {
        val lastRemediatedAt = PAST_DEADLINE.plusHours(3)
        val decision = decide(
            cycle = cycle(program = WSP_ENFORCEMENT, actionDeadlineAt = PAST_DEADLINE),
            issues = listOf(),
            wsp = wsp(
                deadlineAt = PAST_DEADLINE,
                remediatedCount = 2,
                unresolvedCount = 0,
                lastRemediatedAt = lastRemediatedAt,
            ),
        )

        assertThat(decision).isEqualTo(
            close(windowEnd = lastRemediatedAt, closeReason = POST_DEADLINE_REMEDIATE, cooldownStartsAt = null),
        )
    }

    @Test
    fun `WSP unresolved rows before the deadline stay open`() {
        val decision = decide(
            cycle = cycle(program = WSP_ENFORCEMENT),
            issues = listOf(),
            wsp = wsp(),
        )

        assertThat(decision).isEqualTo(BatchCycleCloseDecision.Keep(BatchCycleKeepReason.BEFORE_DEADLINE))
    }

    @Test
    fun `WSP strike uses the 20 percent rule against the published catalog`() {
        val belowShare = decide(
            cycle = cycle(program = WSP_ENFORCEMENT, actionDeadlineAt = PAST_DEADLINE),
            issues = listOf(),
            catalogProductCount = 10,
            wsp = wsp(deadlineAt = PAST_DEADLINE, violationProductCount = 2),
        )
        val aboveShare = decide(
            cycle = cycle(program = WSP_ENFORCEMENT, actionDeadlineAt = PAST_DEADLINE),
            issues = listOf(),
            catalogProductCount = 9,
            wsp = wsp(deadlineAt = PAST_DEADLINE, violationProductCount = 2),
        )

        assertThat((belowShare as BatchCycleCloseDecision.Close).close.countAsViolation).isFalse()
        assertThat((aboveShare as BatchCycleCloseDecision.Close).close.countAsViolation).isTrue()
    }

    @Test
    fun `rows captured before the cycle's first capture are out of scope`() {
        val decision = decide(
            cycle = cycle(),
            issues = listOf(
                issue(status = RESOLVED, capturedAt = FIRST_CAPTURE_AT),
                issue(status = PENDING, capturedAt = FIRST_CAPTURE_AT.minusSeconds(1)),
            ),
        )

        assertThat(decision).isEqualTo(
            close(windowEnd = DEADLINE, closeReason = ALL_REMEDIATED_BEFORE_DEADLINE, cooldownStartsAt = DEADLINE),
        )
    }

    @Test
    fun `open in-cycle appeal keeps the cycle open past the deadline`() {
        val decision = decide(
            cycle = cycle(actionDeadlineAt = PAST_DEADLINE),
            issues = listOf(issue(status = APPEALED)),
            msrpAppeal = appeal(isOpen = true, approved = null, decidedAt = null),
        )

        assertThat(decision).isEqualTo(BatchCycleCloseDecision.Keep(BatchCycleKeepReason.APPEAL_OPEN))
    }

    @Test
    fun `open appeal submitted before the cycle does not hold it past the deadline`() {
        val decision = decide(
            cycle = cycle(actionDeadlineAt = PAST_DEADLINE),
            issues = listOf(issue(status = PENDING)),
            msrpAppeal = appeal(
                isOpen = true,
                approved = null,
                decidedAt = null,
                submittedAt = WINDOW_START.minusDays(1),
            ),
        )

        assertThat(decision).isEqualTo(
            close(windowEnd = PAST_DEADLINE, closeReason = PARTIAL_DOWNRANK, cooldownStartsAt = PAST_DEADLINE),
        )
    }

    @Test
    fun `approved appeal with nothing unresolved closes at the decision without a strike`() {
        val decidedAt = NOW.minusDays(2)
        val decision = decide(
            cycle = cycle(countAsViolation = true),
            issues = listOf(issue(status = REJECTED)),
            msrpAppeal = appeal(isOpen = false, approved = true, decidedAt = decidedAt),
        )

        assertThat(decision).isEqualTo(
            close(windowEnd = decidedAt, closeReason = APPEAL_APPROVED, cooldownStartsAt = decidedAt),
        )
    }

    @Test
    fun `partially approved appeal closes as denied at the decision and keeps the strike rule`() {
        val decidedAt = NOW.minusDays(2)
        val decision = decide(
            cycle = cycle(),
            issues = listOf(issue(status = REJECTED), issue(status = PENDING)),
            msrpAppeal = appeal(isOpen = false, approved = true, decidedAt = decidedAt),
            catalogProductCount = STRIKE_CATALOG_PRODUCT_COUNT,
        )

        assertThat(decision).isEqualTo(
            close(
                windowEnd = decidedAt,
                closeReason = APPEAL_DENIED,
                cooldownStartsAt = decidedAt,
                countAsViolation = true,
            ),
        )
    }

    @Test
    fun `denied appeal before the deadline closes at the decision`() {
        val decidedAt = NOW.minusDays(2)
        val decision = decide(
            cycle = cycle(actionDeadlineAt = DEADLINE),
            issues = listOf(issue(status = PENDING)),
            msrpAppeal = appeal(isOpen = false, approved = false, decidedAt = decidedAt),
        )

        assertThat(decision).isEqualTo(
            close(windowEnd = decidedAt, closeReason = APPEAL_DENIED, cooldownStartsAt = decidedAt),
        )
    }

    @Test
    fun `denied appeal decided after the deadline closes at the decision instead of the deadline`() {
        val deadline = NOW.minusDays(4)
        val decidedAt = NOW.minusDays(1)
        val decision = decide(
            cycle = cycle(actionDeadlineAt = deadline),
            issues = listOf(issue(status = PENDING)),
            msrpAppeal = appeal(isOpen = false, approved = false, decidedAt = decidedAt),
        )

        assertThat(decision).isEqualTo(
            close(windowEnd = decidedAt, closeReason = APPEAL_DENIED, cooldownStartsAt = decidedAt),
        )
    }

    @Test
    fun `MSRP appeal does not decide an Amazon enforcement cycle`() {
        val decision = decide(
            cycle = cycle(program = AMAZON_ENFORCEMENT),
            issues = listOf(issue(source = AMAZON, status = PENDING)),
            msrpAppeal = appeal(isOpen = true, approved = null, decidedAt = null),
        )

        assertThat(decision).isEqualTo(BatchCycleCloseDecision.Keep(BatchCycleKeepReason.BEFORE_DEADLINE))
    }

    @Test
    fun `ops rejecting every row in review closes right away as no violations without a strike`() {
        val decision = decide(
            cycle = cycle(actionDeadlineAt = null, countAsViolation = true),
            issues = listOf(
                issue(status = INVALID, readyForActionsAt = null),
                issue(status = STALE, readyForActionsAt = null),
            ),
        )

        assertThat(decision).isEqualTo(close(windowEnd = NOW, closeReason = NO_VIOLATIONS, cooldownStartsAt = null))
    }

    @Test
    fun `enforcement cycle with no rows in scope does not close as no violations`() {
        val decision = decide(cycle = cycle(actionDeadlineAt = null), issues = listOf())

        assertThat(decision).isEqualTo(BatchCycleCloseDecision.Keep(BatchCycleKeepReason.AWAITING_OUTREACH))
    }

    @Test
    fun `enforcement cycle without a deadline waits for outreach until the open-cycle block expires`() {
        val decision = decide(
            cycle = cycle(actionDeadlineAt = null),
            issues = listOf(issue(status = REVIEW_REQUIRED, readyForActionsAt = null)),
            now = BLOCK_EXPIRES_AT.minusSeconds(1),
        )

        assertThat(decision).isEqualTo(BatchCycleCloseDecision.Keep(BatchCycleKeepReason.AWAITING_OUTREACH))
    }

    @Test
    fun `enforcement cycle without a deadline is stuck in review once the open-cycle block expires`() {
        val decision = decide(
            cycle = cycle(actionDeadlineAt = null),
            issues = listOf(issue(status = REVIEW_REQUIRED, readyForActionsAt = null)),
            now = BLOCK_EXPIRES_AT,
        )

        assertThat(decision).isEqualTo(BatchCycleCloseDecision.StuckInReview)
    }

    @Test
    fun `everything fixed before outreach closes now with the cooldown from now`() {
        val decision = decide(
            cycle = cycle(actionDeadlineAt = null),
            issues = listOf(issue(status = RESOLVED), issue(status = INVALID, readyForActionsAt = null)),
        )

        assertThat(decision).isEqualTo(
            close(windowEnd = NOW, closeReason = ALL_REMEDIATED_BEFORE_DEADLINE, cooldownStartsAt = NOW),
        )
    }

    @Test
    fun `rows still in review keep a partly fixed enforcement cycle open before the deadline`() {
        val decision = decide(
            cycle = cycle(),
            issues = listOf(issue(status = RESOLVED), issue(status = REVIEW_REQUIRED, readyForActionsAt = null)),
        )

        assertThat(decision).isEqualTo(BatchCycleCloseDecision.Keep(BatchCycleKeepReason.BEFORE_DEADLINE))
    }

    @Test
    fun `rows still in review keep a partly fixed enforcement cycle open before outreach`() {
        val decision = decide(
            cycle = cycle(actionDeadlineAt = null),
            issues = listOf(issue(status = RESOLVED), issue(status = REVIEW_REQUIRED, readyForActionsAt = null)),
        )

        assertThat(decision).isEqualTo(BatchCycleCloseDecision.Keep(BatchCycleKeepReason.AWAITING_OUTREACH))
    }

    @Test
    fun `enforcement cycle with unresolved rows before the deadline stays open`() {
        val decision = decide(cycle = cycle(), issues = listOf(issue(status = PENDING)))

        assertThat(decision).isEqualTo(BatchCycleCloseDecision.Keep(BatchCycleKeepReason.BEFORE_DEADLINE))
    }

    @Test
    fun `everything fixed before the deadline closes early with the cooldown from the deadline`() {
        val decision = decide(cycle = cycle(), issues = listOf(issue(status = RESOLVED)))

        assertThat(decision).isEqualTo(
            close(windowEnd = DEADLINE, closeReason = ALL_REMEDIATED_BEFORE_DEADLINE, cooldownStartsAt = DEADLINE),
        )
    }

    @Test
    fun `unresolved rows at the deadline close as partial downrank with the cooldown from the deadline`() {
        val decision = decide(
            cycle = cycle(actionDeadlineAt = PAST_DEADLINE),
            issues = listOf(issue(status = RESOLVED), issue(status = PENDING)),
            catalogProductCount = NO_STRIKE_CATALOG_PRODUCT_COUNT,
        )

        assertThat(decision).isEqualTo(
            close(windowEnd = PAST_DEADLINE, closeReason = PARTIAL_DOWNRANK, cooldownStartsAt = PAST_DEADLINE),
        )
    }

    @Test
    fun `everything fixed after the deadline closes as post deadline remediation without a cooldown`() {
        val decision = decide(
            cycle = cycle(actionDeadlineAt = PAST_DEADLINE),
            issues = listOf(issue(status = RESOLVED)),
        )

        assertThat(decision).isEqualTo(
            close(windowEnd = NOW, closeReason = POST_DEADLINE_REMEDIATE, cooldownStartsAt = null),
        )
    }

    @Test
    fun `everything fixed before the deadline and evaluated after it closes with the cooldown from the deadline`() {
        val decision = decide(
            cycle = cycle(actionDeadlineAt = PAST_DEADLINE),
            issues = listOf(
                issue(status = RESOLVED, statusChangedAt = PAST_DEADLINE.minusDays(2)),
                issue(status = RESOLVED, statusChangedAt = PAST_DEADLINE.minusHours(1)),
            ),
        )

        assertThat(decision).isEqualTo(
            close(
                windowEnd = PAST_DEADLINE,
                closeReason = ALL_REMEDIATED_BEFORE_DEADLINE,
                cooldownStartsAt = PAST_DEADLINE,
            ),
        )
    }

    @Test
    fun `a fix with no recorded time evaluated after the deadline falls back to the run time`() {
        val decision = decide(
            cycle = cycle(actionDeadlineAt = PAST_DEADLINE),
            issues = listOf(
                issue(status = RESOLVED, statusChangedAt = PAST_DEADLINE.minusDays(2)),
                issue(status = RESOLVED, statusChangedAt = null),
            ),
        )

        assertThat(decision).isEqualTo(
            close(windowEnd = NOW, closeReason = POST_DEADLINE_REMEDIATE, cooldownStartsAt = null),
        )
    }

    @Test
    fun `last in-cycle fix after the deadline closes at that fix without a cooldown`() {
        val lastRemediatedAt = PAST_DEADLINE.plusHours(2)
        val decision = decide(
            cycle = cycle(program = AMAZON_ENFORCEMENT, actionDeadlineAt = PAST_DEADLINE),
            issues = listOf(
                issue(source = AMAZON, status = RESOLVED, statusChangedAt = PAST_DEADLINE.minusDays(1)),
                issue(source = AMAZON, status = RESOLVED, statusChangedAt = lastRemediatedAt),
                issue(status = RESOLVED, statusChangedAt = NOW),
            ),
        )

        assertThat(decision).isEqualTo(
            close(windowEnd = lastRemediatedAt, closeReason = POST_DEADLINE_REMEDIATE, cooldownStartsAt = null),
        )
    }

    @Test
    fun `rows still in review at the deadline close as no action without a cooldown`() {
        val decision = decide(
            cycle = cycle(actionDeadlineAt = PAST_DEADLINE),
            issues = listOf(issue(status = REVIEW_REQUIRED, readyForActionsAt = null)),
        )

        assertThat(decision).isEqualTo(
            close(windowEnd = PAST_DEADLINE, closeReason = NO_ACTION, cooldownStartsAt = null),
        )
    }

    @Test
    fun `an extended deadline keeps the cycle open past the original deadline`() {
        val extendedDeadline = NOW.plusDays(3)
        val issues = listOf(issue(status = PENDING))

        val beforeExtension = decide(cycle = cycle(actionDeadlineAt = PAST_DEADLINE), issues = issues)
        val afterExtension = decide(cycle = cycle(actionDeadlineAt = extendedDeadline), issues = issues)
        val atExtendedDeadline = decide(
            cycle = cycle(actionDeadlineAt = extendedDeadline),
            issues = issues,
            now = extendedDeadline,
        )

        assertThat((beforeExtension as BatchCycleCloseDecision.Close).close.closeReason).isEqualTo(PARTIAL_DOWNRANK)
        assertThat(afterExtension).isEqualTo(BatchCycleCloseDecision.Keep(BatchCycleKeepReason.BEFORE_DEADLINE))
        assertThat(atExtendedDeadline).isEqualTo(
            close(windowEnd = extendedDeadline, closeReason = PARTIAL_DOWNRANK, cooldownStartsAt = extendedDeadline),
        )
    }

    @Test
    fun `enforcement strike uses the 20 percent rule against the published catalog`() {
        val issues = listOf(issue(status = PENDING))

        val belowShare = decide(
            cycle = cycle(actionDeadlineAt = PAST_DEADLINE),
            issues = issues,
            catalogProductCount = NO_STRIKE_CATALOG_PRODUCT_COUNT,
        )
        val aboveShare = decide(
            cycle = cycle(actionDeadlineAt = PAST_DEADLINE),
            issues = issues,
            catalogProductCount = STRIKE_CATALOG_PRODUCT_COUNT,
        )

        assertThat((belowShare as BatchCycleCloseDecision.Close).close.countAsViolation).isFalse()
        assertThat((aboveShare as BatchCycleCloseDecision.Close).close.countAsViolation).isTrue()
    }

    @Test
    fun `stored strike on the cycle is kept at close`() {
        val decision = decide(
            cycle = cycle(actionDeadlineAt = PAST_DEADLINE, countAsViolation = true),
            issues = listOf(issue(status = PENDING)),
            catalogProductCount = NO_STRIKE_CATALOG_PRODUCT_COUNT,
        )

        assertThat((decision as BatchCycleCloseDecision.Close).close.countAsViolation).isTrue()
    }

    @Test
    fun `remediation counts rows without a ready for actions stamp`() {
        val decision = decide(
            cycle = cycle(program = OVERPRICE_REMEDIATION),
            issues = listOf(issue(isEgregious = false, status = PENDING, readyForActionsAt = null)),
        )

        assertThat(decision).isEqualTo(BatchCycleCloseDecision.Keep(BatchCycleKeepReason.REMEDIATION_IN_PROGRESS))
    }

    @Test
    fun `remediation with everything fixed closes now with a cooldown and no strike`() {
        val decision = decide(
            cycle = cycle(program = OVERPRICE_REMEDIATION),
            issues = listOf(
                issue(isEgregious = false, status = RESOLVED, readyForActionsAt = null),
                issue(isEgregious = false, status = STALE, readyForActionsAt = null),
            ),
            catalogProductCount = STRIKE_CATALOG_PRODUCT_COUNT,
        )

        assertThat(decision).isEqualTo(
            close(windowEnd = NOW, closeReason = ALL_REMEDIATED_BEFORE_DEADLINE, cooldownStartsAt = NOW),
        )
    }

    @Test
    fun `remediation where every row went stale closes now as no action without a cooldown`() {
        val decision = decide(
            cycle = cycle(program = UNDERPRICE_REMEDIATION),
            issues = listOf(
                issue(issueType = UNDERPRICED, isEgregious = false, status = STALE),
                issue(issueType = UNDERPRICED, isEgregious = false, status = INVALID),
            ),
        )

        assertThat(decision).isEqualTo(close(windowEnd = NOW, closeReason = NO_ACTION, cooldownStartsAt = null))
    }

    @Test
    fun `remediation rows still in review keep the cycle open`() {
        val decision = decide(
            cycle = cycle(program = OVERPRICE_REMEDIATION),
            issues = listOf(
                issue(isEgregious = false, status = RESOLVED),
                issue(isEgregious = false, status = REVIEW_REQUIRED, readyForActionsAt = null),
            ),
        )

        assertThat(decision).isEqualTo(BatchCycleCloseDecision.Keep(BatchCycleKeepReason.REMEDIATION_IN_PROGRESS))
    }

    @Test
    fun `remediation with some rows fixed closes as partial remediation at 30 days`() {
        val windowStart = NOW.minusDays(31)
        val decision = decide(
            cycle = cycle(program = OVERPRICE_REMEDIATION, windowStart = windowStart),
            issues = listOf(
                issue(isEgregious = false, status = RESOLVED),
                issue(isEgregious = false, status = PENDING),
            ),
        )

        val cappedAt = windowStart.plusDays(30)
        assertThat(decision).isEqualTo(
            close(windowEnd = cappedAt, closeReason = PARTIAL_REMEDIATION, cooldownStartsAt = cappedAt),
        )
    }

    @Test
    fun `remediation with nothing fixed closes as no action at 30 days`() {
        val windowStart = NOW.minusDays(30)
        val decision = decide(
            cycle = cycle(program = UNDERPRICE_REMEDIATION, windowStart = windowStart),
            issues = listOf(issue(issueType = UNDERPRICED, isEgregious = false, status = PENDING)),
        )

        assertThat(decision).isEqualTo(close(windowEnd = NOW, closeReason = NO_ACTION, cooldownStartsAt = null))
    }

    @Test
    fun `remediation cycle with no rows in scope stays open until 30 days`() {
        val decision = decide(cycle = cycle(program = OVERPRICE_REMEDIATION), issues = listOf())

        assertThat(decision).isEqualTo(BatchCycleCloseDecision.Keep(BatchCycleKeepReason.REMEDIATION_IN_PROGRESS))
    }

    private fun issue(
        source: ProductUniverseProductOptionPriceSource = BRAND_WEBSITE,
        issueType: ProductUniverseProductOptionPriceIssueType = OVERPRICED,
        isEgregious: Boolean = true,
        status: ProductUniverseProductOptionPriceStatus,
        capturedAt: DateTime = FIRST_CAPTURE_AT,
        readyForActionsAt: DateTime? = WINDOW_START,
        statusChangedAt: DateTime? = null,
    ): MsrpMispricingIssueSnapshot {
        return BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
            source = source,
            issueType = issueType,
            isEgregious = isEgregious,
            status = status,
            capturedAt = capturedAt,
            readyForActionsAt = readyForActionsAt,
            statusChangedAt = statusChangedAt,
        )
    }

    private fun decide(
        cycle: OpenBatchCycleSnapshot,
        issues: List<MsrpMispricingIssueSnapshot>,
        msrpAppeal: AppealDecisionSnapshot? = null,
        catalogProductCount: Int = NO_STRIKE_CATALOG_PRODUCT_COUNT,
        now: DateTime = NOW,
        wsp: WholesalePriceAuditSnapshot? = null,
    ): BatchCycleCloseDecision {
        return BatchCycleCloseCalculator.decide(
            input = BatchCycleCloseInput(
                cycle = cycle,
                issues = issues,
                msrpAppeal = msrpAppeal,
                catalogProductCount = catalogProductCount,
                wsp = wsp,
            ),
            now = now,
        )
    }

    private fun wsp(
        deadlineAt: DateTime? = DEADLINE,
        violationProductCount: Int = 2,
        remediatedCount: Int = 0,
        unresolvedCount: Int = 2,
        lastRemediatedAt: DateTime? = null,
        appeal: AppealDecisionSnapshot? = null,
    ): WholesalePriceAuditSnapshot {
        return BrandPricingIssueCycleRefreshFixtures.wsp(appeal = appeal).copy(
            deadlineAt = deadlineAt,
            violationProductCount = violationProductCount,
            remediatedCount = remediatedCount,
            unresolvedCount = unresolvedCount,
            lastRemediatedAt = lastRemediatedAt,
        )
    }

    private fun cycle(
        program: PricingProgram = MSRP_ENFORCEMENT,
        windowStart: DateTime = WINDOW_START,
        actionDeadlineAt: DateTime? = DEADLINE,
        countAsViolation: Boolean = false,
    ): OpenBatchCycleSnapshot {
        return OpenBatchCycleSnapshot(
            program = program,
            windowStart = windowStart,
            firstCaptureAt = FIRST_CAPTURE_AT,
            actionDeadlineAt = actionDeadlineAt,
            cooldownBlockExpiresAt = BLOCK_EXPIRES_AT,
            countAsViolation = countAsViolation,
        )
    }

    private fun appeal(
        isOpen: Boolean,
        approved: Boolean?,
        decidedAt: DateTime?,
        submittedAt: DateTime = WINDOW_START,
    ): AppealDecisionSnapshot {
        return AppealDecisionSnapshot(
            isOpen = isOpen,
            approved = approved,
            decidedAt = decidedAt,
            submittedAt = submittedAt,
        )
    }

    private fun close(
        windowEnd: DateTime,
        closeReason: BrandPricingIssueCycleCloseReason,
        cooldownStartsAt: DateTime?,
        countAsViolation: Boolean = false,
    ): BatchCycleCloseDecision.Close {
        return BatchCycleCloseDecision.Close(
            CloseOpenCycle(
                windowEnd = windowEnd,
                closeReason = closeReason,
                cooldownStartsAt = cooldownStartsAt,
                countAsViolation = countAsViolation,
            ),
        )
    }
}
