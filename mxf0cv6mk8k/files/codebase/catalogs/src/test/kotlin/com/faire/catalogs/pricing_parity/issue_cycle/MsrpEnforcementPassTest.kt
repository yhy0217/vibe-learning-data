package com.faire.catalogs.pricing_parity.issue_cycle

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.APPEAL_APPROVED
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.NO_ACTION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.PARTIAL_DOWNRANK
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason.POST_DEADLINE_REMEDIATE
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.SKIPPED_AUDIT_IN_PROGRESS
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.AMAZON
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.APPEALED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.INVALID
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.REJECTED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.RESOLVED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED
import com.faire.catalogs.pricing_parity.issue_cycle.BrandPricingIssueCycleRefreshFixtures.NOW
import com.faire.catalogs.pricing_parity.issue_cycle.BrandPricingIssueCycleRefreshFixtures.RESOLUTION_DEADLINE_DAYS
import com.faire.catalogs.pricing_parity.issue_cycle.BrandPricingIssueCycleRefreshFixtures.WINDOW_START
import com.faire.catalogs.pricing_parity.issue_cycle.service.AppealDecisionSnapshot
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycleRefreshCalculator.decide
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycleRefreshDecision
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEnforcementPassTest {
    @Test
    fun `egregious overprice stamped ready for actions opens MSRP enforcement`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(isEgregious = true, readyForActionsAt = WINDOW_START),
                ),
            ),
            NOW,
        )

        assertThat(decision).isEqualTo(
            BrandPricingIssueCycleRefreshDecision.OpenCycle(
                program = MSRP_ENFORCEMENT,
                windowStart = WINDOW_START,
                countAsViolation = true,
                sourceAuditToken = null,
                firstIngestion = WINDOW_START,
                lastIngestion = WINDOW_START,
                firstCaptureAt = WINDOW_START.minusDays(1),
                lastCaptureAt = WINDOW_START.minusDays(1),
            ),
        )
    }

    @Test
    fun `egregious Amazon issues open Amazon enforcement`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        source = AMAZON,
                        isEgregious = true,
                        readyForActionsAt = WINDOW_START,
                    ),
                ),
            ),
            NOW,
        )

        assertThat((decision as BrandPricingIssueCycleRefreshDecision.OpenCycle).program)
            .isEqualTo(AMAZON_ENFORCEMENT)
    }

    @Test
    fun `MSRP enforcement counts as a violation only when issue products exceed 20 percent of the catalog`() {
        val productToken = Token.generate<PRODUCT>()
        val issues = listOf(
            BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                productToken = productToken,
                isEgregious = true,
                readyForActionsAt = WINDOW_START,
            ),
            BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                productToken = productToken,
                isEgregious = false,
                readyForActionsAt = WINDOW_START,
            ),
            BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                status = REVIEW_REQUIRED,
                isEgregious = true,
                readyForActionsAt = null,
            ),
        )

        val atShare = decide(BrandPricingIssueCycleRefreshFixtures.input(msrpMispricingIssues = issues, catalogProductCount = 5), NOW)
        val aboveShare = decide(BrandPricingIssueCycleRefreshFixtures.input(msrpMispricingIssues = issues, catalogProductCount = 4), NOW)

        assertThat((atShare as BrandPricingIssueCycleRefreshDecision.OpenCycle).countAsViolation).isFalse()
        assertThat((aboveShare as BrandPricingIssueCycleRefreshDecision.OpenCycle).countAsViolation).isTrue()
    }

    @Test
    fun `MSRP violation numerator counts unresolved and resolved products and ignores rejected rows`() {
        val pendingProduct = Token.generate<PRODUCT>()
        val resolvedProduct = Token.generate<PRODUCT>()
        val rejectedProduct = Token.generate<PRODUCT>()
        val skippedProduct = Token.generate<PRODUCT>()
        val opener = BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
            productToken = pendingProduct,
            isEgregious = true,
            readyForActionsAt = WINDOW_START,
        )
        val withoutResolved = listOf(
            opener,
            BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                productToken = rejectedProduct,
                status = REJECTED,
                isEgregious = true,
                readyForActionsAt = WINDOW_START,
            ),
            BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                productToken = skippedProduct,
                reviewStatus = SKIPPED_AUDIT_IN_PROGRESS,
                isEgregious = true,
                readyForActionsAt = WINDOW_START,
            ),
        )
        val withResolved = withoutResolved + BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
            productToken = resolvedProduct,
            status = RESOLVED,
            isEgregious = true,
            readyForActionsAt = WINDOW_START,
        )

        val ignoredExtras = decide(
            BrandPricingIssueCycleRefreshFixtures.input(msrpMispricingIssues = withoutResolved, catalogProductCount = 5),
            NOW,
        )
        val countedResolved = decide(
            BrandPricingIssueCycleRefreshFixtures.input(msrpMispricingIssues = withResolved, catalogProductCount = 5),
            NOW,
        )

        assertThat((ignoredExtras as BrandPricingIssueCycleRefreshDecision.OpenCycle).countAsViolation).isFalse()
        assertThat((countedResolved as BrandPricingIssueCycleRefreshDecision.OpenCycle).countAsViolation).isTrue()
    }

    @Test
    fun `window start uses only egregious brand-facing ready stamps`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        isEgregious = false,
                        readyForActionsAt = WINDOW_START.minusDays(3),
                    ),
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(isEgregious = true, readyForActionsAt = WINDOW_START),
                ),
            ),
            NOW,
        )

        assertThat((decision as BrandPricingIssueCycleRefreshDecision.OpenCycle).windowStart).isEqualTo(WINDOW_START)
    }

    @Test
    fun `mixed Amazon and brand-website issues open MSRP enforcement`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        source = AMAZON,
                        isEgregious = true,
                        readyForActionsAt = WINDOW_START,
                    ),
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(isEgregious = true, readyForActionsAt = WINDOW_START),
                ),
            ),
            NOW,
        )

        assertThat((decision as BrandPricingIssueCycleRefreshDecision.OpenCycle).program).isEqualTo(MSRP_ENFORCEMENT)
    }

    @Test
    fun `egregious issues without ready for actions do not open a cycle`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(isEgregious = true, readyForActionsAt = null),
                ),
            ),
            NOW,
        )

        assertThat(decision).isEqualTo(BrandPricingIssueCycleRefreshDecision.NoWrite)
    }

    @Test
    fun `all remediates before deadline close from the extended window end`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        status = RESOLVED,
                        isEgregious = true,
                        readyForActionsAt = WINDOW_START,
                    ),
                ),
            ),
            NOW,
        )

        val expectedDeadline = WINDOW_START.plusDays(RESOLUTION_DEADLINE_DAYS)
        assertThat(decision).isEqualTo(
            BrandPricingIssueCycleRefreshDecision.CloseOpenCycle(
                windowEnd = expectedDeadline,
                closeReason = ALL_REMEDIATED_BEFORE_DEADLINE,
                cooldownStartsAt = expectedDeadline,
                countAsViolation = true,
            ),
        )
    }

    @Test
    fun `all remediates after deadline close as post deadline with no cooldown`() {
        val readyAt = NOW.minusDays(20)
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(windowStart = readyAt),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        status = RESOLVED,
                        isEgregious = true,
                        readyForActionsAt = readyAt,
                    ),
                ),
            ),
            NOW,
        )

        assertThat(decision).isEqualTo(
            BrandPricingIssueCycleRefreshDecision.CloseOpenCycle(
                windowEnd = NOW,
                closeReason = POST_DEADLINE_REMEDIATE,
                cooldownStartsAt = null,
                countAsViolation = true,
            ),
        )
    }

    @Test
    fun `enforcement past deadline with remaining issues closes as partial downrank`() {
        val readyAt = NOW.minusDays(20)
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(windowStart = readyAt),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        status = RESOLVED,
                        isEgregious = true,
                        readyForActionsAt = readyAt,
                    ),
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        capturedAt = readyAt.minusDays(1),
                        status = PENDING,
                        isEgregious = true,
                        readyForActionsAt = readyAt,
                    ),
                ),
            ),
            NOW,
        )

        val expectedDeadline = readyAt.plusDays(RESOLUTION_DEADLINE_DAYS)
        assertThat(decision).isEqualTo(
            BrandPricingIssueCycleRefreshDecision.CloseOpenCycle(
                windowEnd = expectedDeadline,
                closeReason = PARTIAL_DOWNRANK,
                cooldownStartsAt = expectedDeadline,
                countAsViolation = true,
            ),
        )
    }

    @Test
    fun `stale or invalid mispricing issues past the deadline closes as no action`() {
        val readyAt = NOW.minusDays(20)
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(windowStart = readyAt),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        status = INVALID,
                        isEgregious = true,
                        readyForActionsAt = readyAt,
                    ),
                ),
            ),
            NOW,
        )

        assertThat(decision).isEqualTo(
            BrandPricingIssueCycleRefreshDecision.CloseOpenCycle(
                windowEnd = readyAt.plusDays(RESOLUTION_DEADLINE_DAYS),
                closeReason = NO_ACTION,
                cooldownStartsAt = null,
                countAsViolation = false,
            ),
        )
    }

    @Test
    fun `open appeal does not close the cycle`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        status = PENDING,
                        isEgregious = true,
                        readyForActionsAt = WINDOW_START,
                    ),
                ),
                msrpAppeal = AppealDecisionSnapshot(
                    isOpen = true,
                    approved = null,
                    decidedAt = null,
                    submittedAt = WINDOW_START,
                ),
            ),
            NOW,
        )

        val update = decision as BrandPricingIssueCycleRefreshDecision.UpdateOpenCycle
        assertThat(update.countAsViolation).isTrue()
    }

    @Test
    fun `approved MSRP appeal closes from the decision date when no unresolved issues remain`() {
        val decidedAt = NOW.minusDays(1)
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(countAsViolation = true),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        status = RESOLVED,
                        isEgregious = true,
                        readyForActionsAt = WINDOW_START,
                    ),
                ),
                msrpAppeal = AppealDecisionSnapshot(
                    isOpen = false,
                    approved = true,
                    decidedAt = decidedAt,
                    submittedAt = WINDOW_START,
                ),
                catalogProductCount = 5,
            ),
            NOW,
        )

        assertThat(decision).isEqualTo(
            BrandPricingIssueCycleRefreshDecision.CloseOpenCycle(
                windowEnd = decidedAt,
                closeReason = APPEAL_APPROVED,
                cooldownStartsAt = decidedAt,
                countAsViolation = false,
            ),
        )
    }

    @Test
    fun `denied MSRP appeal does not close the cycle`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(isEgregious = true, readyForActionsAt = WINDOW_START),
                ),
                msrpAppeal = AppealDecisionSnapshot(
                    isOpen = false,
                    approved = false,
                    decidedAt = NOW.minusDays(1),
                    submittedAt = WINDOW_START,
                ),
            ),
            NOW,
        )

        val update = decision as BrandPricingIssueCycleRefreshDecision.UpdateOpenCycle
        assertThat(update.countAsViolation).isTrue()
    }

    @Test
    fun `denied MSRP appeal past the deadline closes as partial downrank`() {
        val readyAt = NOW.minusDays(20)
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(windowStart = readyAt),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        status = PENDING,
                        isEgregious = true,
                        readyForActionsAt = readyAt,
                    ),
                ),
                msrpAppeal = AppealDecisionSnapshot(
                    isOpen = false,
                    approved = false,
                    decidedAt = NOW.minusDays(1),
                    submittedAt = readyAt,
                ),
            ),
            NOW,
        )

        val expectedDeadline = readyAt.plusDays(RESOLUTION_DEADLINE_DAYS)
        assertThat(decision).isEqualTo(
            BrandPricingIssueCycleRefreshDecision.CloseOpenCycle(
                windowEnd = expectedDeadline,
                closeReason = PARTIAL_DOWNRANK,
                cooldownStartsAt = expectedDeadline,
                countAsViolation = true,
            ),
        )
    }

    @Test
    fun `appealed issue status without an in-cycle open appeal does not hold past the deadline`() {
        val readyAt = NOW.minusDays(20)
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(windowStart = readyAt),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        status = APPEALED,
                        isEgregious = true,
                        readyForActionsAt = readyAt,
                    ),
                ),
            ),
            NOW,
        )

        val expectedDeadline = readyAt.plusDays(RESOLUTION_DEADLINE_DAYS)
        assertThat(decision).isEqualTo(
            BrandPricingIssueCycleRefreshDecision.CloseOpenCycle(
                windowEnd = expectedDeadline,
                closeReason = PARTIAL_DOWNRANK,
                cooldownStartsAt = expectedDeadline,
                countAsViolation = true,
            ),
        )
    }

    @Test
    fun `approved MSRP appeal does not close an Amazon enforcement cycle`() {
        val decidedAt = NOW.minusDays(1)
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(program = AMAZON_ENFORCEMENT),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        source = AMAZON,
                        status = RESOLVED,
                        isEgregious = true,
                        readyForActionsAt = WINDOW_START,
                    ),
                ),
                msrpAppeal = AppealDecisionSnapshot(
                    isOpen = false,
                    approved = true,
                    decidedAt = decidedAt,
                    submittedAt = WINDOW_START,
                ),
            ),
            NOW,
        )

        val expectedDeadline = WINDOW_START.plusDays(RESOLUTION_DEADLINE_DAYS)
        assertThat(decision).isEqualTo(
            BrandPricingIssueCycleRefreshDecision.CloseOpenCycle(
                windowEnd = expectedDeadline,
                closeReason = ALL_REMEDIATED_BEFORE_DEADLINE,
                cooldownStartsAt = expectedDeadline,
                countAsViolation = true,
            ),
        )
    }

    @Test
    fun `stale open appeal does not block close`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        status = RESOLVED,
                        isEgregious = true,
                        readyForActionsAt = WINDOW_START,
                    ),
                ),
                msrpAppeal = AppealDecisionSnapshot(
                    isOpen = true,
                    approved = null,
                    decidedAt = null,
                    submittedAt = WINDOW_START.minusDays(20),
                ),
            ),
            NOW,
        )

        val expectedDeadline = WINDOW_START.plusDays(RESOLUTION_DEADLINE_DAYS)
        assertThat(decision).isEqualTo(
            BrandPricingIssueCycleRefreshDecision.CloseOpenCycle(
                windowEnd = expectedDeadline,
                closeReason = ALL_REMEDIATED_BEFORE_DEADLINE,
                cooldownStartsAt = expectedDeadline,
                countAsViolation = true,
            ),
        )
    }

    @Test
    fun `stale approved appeal does not close the current cycle`() {
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        status = RESOLVED,
                        isEgregious = true,
                        readyForActionsAt = WINDOW_START,
                    ),
                ),
                msrpAppeal = AppealDecisionSnapshot(
                    isOpen = false,
                    approved = true,
                    decidedAt = NOW.minusDays(1),
                    submittedAt = WINDOW_START.minusDays(12),
                ),
            ),
            NOW,
        )

        val expectedDeadline = WINDOW_START.plusDays(RESOLUTION_DEADLINE_DAYS)
        assertThat(decision).isEqualTo(
            BrandPricingIssueCycleRefreshDecision.CloseOpenCycle(
                windowEnd = expectedDeadline,
                closeReason = ALL_REMEDIATED_BEFORE_DEADLINE,
                cooldownStartsAt = expectedDeadline,
                countAsViolation = true,
            ),
        )
    }

    @Test
    fun `extended deadline keeps an enforcement cycle with unresolved issues open past the derived deadline`() {
        val readyAt = NOW.minusDays(20)
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(
                    windowStart = readyAt,
                    actionDeadlineAt = NOW.plusDays(3),
                ),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        status = PENDING,
                        isEgregious = true,
                        readyForActionsAt = readyAt,
                    ),
                ),
            ),
            NOW,
        )

        assertThat(decision).isInstanceOf(BrandPricingIssueCycleRefreshDecision.UpdateOpenCycle::class.java)
    }

    @Test
    fun `extended deadline keeps an Amazon enforcement cycle open past the derived deadline`() {
        val readyAt = NOW.minusDays(20)
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(
                    program = AMAZON_ENFORCEMENT,
                    windowStart = readyAt,
                    actionDeadlineAt = NOW.plusDays(3),
                ),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        source = AMAZON,
                        status = PENDING,
                        isEgregious = true,
                        readyForActionsAt = readyAt,
                    ),
                ),
            ),
            NOW,
        )

        assertThat(decision).isInstanceOf(BrandPricingIssueCycleRefreshDecision.UpdateOpenCycle::class.java)
    }

    @Test
    fun `enforcement past its extended deadline with remaining issues closes as partial downrank at that deadline`() {
        val readyAt = NOW.minusDays(20)
        val extendedDeadline = NOW.minusDays(1)
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(
                    windowStart = readyAt,
                    actionDeadlineAt = extendedDeadline,
                ),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        status = PENDING,
                        isEgregious = true,
                        readyForActionsAt = readyAt,
                    ),
                ),
            ),
            NOW,
        )

        assertThat(decision).isEqualTo(
            BrandPricingIssueCycleRefreshDecision.CloseOpenCycle(
                windowEnd = extendedDeadline,
                closeReason = PARTIAL_DOWNRANK,
                cooldownStartsAt = extendedDeadline,
                countAsViolation = true,
            ),
        )
    }

    @Test
    fun `remediation after the derived deadline but before the extended deadline closes as remediated before deadline`() {
        val readyAt = NOW.minusDays(20)
        val extendedDeadline = NOW.plusDays(3)
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(
                    windowStart = readyAt,
                    actionDeadlineAt = extendedDeadline,
                ),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        status = RESOLVED,
                        isEgregious = true,
                        readyForActionsAt = readyAt,
                        statusChangedAt = NOW.minusDays(2),
                    ),
                ),
            ),
            NOW,
        )

        assertThat(decision).isEqualTo(
            BrandPricingIssueCycleRefreshDecision.CloseOpenCycle(
                windowEnd = extendedDeadline,
                closeReason = ALL_REMEDIATED_BEFORE_DEADLINE,
                cooldownStartsAt = extendedDeadline,
                countAsViolation = true,
            ),
        )
    }

    @Test
    fun `stored deadline earlier than the derived deadline closes the cycle at the stored deadline`() {
        val readyAt = NOW.minusDays(10)
        val storedDeadline = NOW.minusDays(1)
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(
                    windowStart = readyAt,
                    actionDeadlineAt = storedDeadline,
                ),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        status = PENDING,
                        isEgregious = true,
                        readyForActionsAt = readyAt,
                    ),
                ),
            ),
            NOW,
        )

        assertThat(decision).isEqualTo(
            BrandPricingIssueCycleRefreshDecision.CloseOpenCycle(
                windowEnd = storedDeadline,
                closeReason = PARTIAL_DOWNRANK,
                cooldownStartsAt = storedDeadline,
                countAsViolation = true,
            ),
        )
    }

    @Test
    fun `resolved issue ingested later does not hold the cycle open past the stored deadline`() {
        val firstReadyAt = NOW.minusDays(20)
        val extendedDeadline = firstReadyAt.plusDays(16)
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(
                    windowStart = firstReadyAt,
                    actionDeadlineAt = extendedDeadline,
                ),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        status = PENDING,
                        isEgregious = true,
                        readyForActionsAt = firstReadyAt,
                    ),
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        status = RESOLVED,
                        isEgregious = true,
                        readyForActionsAt = firstReadyAt.plusDays(5),
                        statusChangedAt = firstReadyAt.plusDays(6),
                    ),
                ),
            ),
            NOW,
        )

        assertThat(decision).isEqualTo(
            BrandPricingIssueCycleRefreshDecision.CloseOpenCycle(
                windowEnd = extendedDeadline,
                closeReason = PARTIAL_DOWNRANK,
                cooldownStartsAt = extendedDeadline,
                countAsViolation = true,
            ),
        )
    }

    @Test
    fun `extended deadline is ignored and the cycle closes on the derived deadline when stored deadline reads are off`() {
        val readyAt = NOW.minusDays(20)
        val decision = decide(
            BrandPricingIssueCycleRefreshFixtures.input(
                openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle(
                    windowStart = readyAt,
                    actionDeadlineAt = NOW.plusDays(3),
                ),
                msrpMispricingIssues = listOf(
                    BrandPricingIssueCycleRefreshFixtures.msrpMispricingIssue(
                        status = PENDING,
                        isEgregious = true,
                        readyForActionsAt = readyAt,
                    ),
                ),
                isStoredDeadlineReadEnabled = false,
            ),
            NOW,
        )

        val derivedDeadline = readyAt.plusDays(RESOLUTION_DEADLINE_DAYS)
        assertThat(decision).isEqualTo(
            BrandPricingIssueCycleRefreshDecision.CloseOpenCycle(
                windowEnd = derivedDeadline,
                closeReason = PARTIAL_DOWNRANK,
                cooldownStartsAt = derivedDeadline,
                countAsViolation = true,
            ),
        )
    }

    @Test
    fun `open MSRP cycle with no mispricing snapshot does not write`() {
        assertThat(decide(BrandPricingIssueCycleRefreshFixtures.input(openCycle = BrandPricingIssueCycleRefreshFixtures.openCycle()), NOW))
            .isEqualTo(BrandPricingIssueCycleRefreshDecision.NoWrite)
    }
}
