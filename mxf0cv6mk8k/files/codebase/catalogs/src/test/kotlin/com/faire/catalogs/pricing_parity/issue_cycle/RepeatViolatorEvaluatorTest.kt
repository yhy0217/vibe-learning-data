package com.faire.catalogs.pricing_parity.issue_cycle

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.OVERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.UNDERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycle
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueHistory
import com.faire.catalogs.pricing_parity.issue_cycle.service.RepeatViolatorEvaluator
import com.faire.catalogs.pricing_parity.issue_cycle.service.RepeatViolatorStrikes
import com.faire.catalogs.pricing_parity.issue_cycle.service.RepeatViolatorVerdict
import com.faire.catalogs.settings.RepeatViolatorSettings.REPEAT_VIOLATOR_STRIKES_COUNT_FROM
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

@TagProductArea(ProductArea.PRICING_PARITY)
internal class RepeatViolatorEvaluatorTest {
    private val now = DateTime.parse("2026-06-15T12:00:00Z")
    private val brandToken = Token.generate<BRAND>()
    private val settings: Settings = mockk()
    private val evaluator = RepeatViolatorEvaluator(settings)

    @BeforeEach
    fun setUp() {
        every { settings.get(REPEAT_VIOLATOR_STRIKES_COUNT_FROM) } returns 0L
    }

    @Test
    fun `empty history is not a repeat violator`() {
        assertThat(evaluate(listOf())).isNull()
    }

    @ParameterizedTest
    @CsvSource(
        "WSP_ENFORCEMENT, 2, false",
        "WSP_ENFORCEMENT, 3, true",
        "WSP_ENFORCEMENT, 4, true",
        "MSRP_ENFORCEMENT, 4, false",
        "MSRP_ENFORCEMENT, 5, true",
        "MSRP_ENFORCEMENT, 6, true",
    )
    fun `program is a repeat violator at or above its strike threshold`(
        program: PricingProgram,
        strikeCount: Int,
        isRepeatViolator: Boolean,
    ) {
        val strikes = strikes(program, count = strikeCount)

        val verdict = evaluate(strikes)

        if (isRepeatViolator) {
            assertThat(verdict).isEqualTo(
                RepeatViolatorVerdict(
                    programs = setOf(program),
                    countedCycles = strikes.sortedBy { it.windowEnd },
                ),
            )
        } else {
            assertThat(verdict).isNull()
        }
    }

    @Test
    fun `immaterial open and pre-reset cycles are not strikes`() {
        val history = strikes(WSP_ENFORCEMENT, count = 2) + listOf(
            cycle(WSP_ENFORCEMENT, windowEnd = now.minusDays(30), countAsViolation = false),
            cycle(WSP_ENFORCEMENT, windowEnd = null, countAsViolation = true),
            cycle(WSP_ENFORCEMENT, windowEnd = now.minusDays(3).minusMonths(12).minusDays(1), countAsViolation = true),
        )

        assertThat(evaluate(history)).isNull()
    }

    @Test
    fun `strikes more than 12 months apart in total count while no gap between them reaches 12 months`() {
        val countedCycles = listOf("2027-01-15", "2027-11-15", "2028-09-15").map { date ->
            cycle(WSP_ENFORCEMENT, windowEnd = DateTime.parse("${date}T00:00:00Z"), countAsViolation = true)
        }

        val verdict = evaluator.evaluate(
            BrandPricingIssueHistory.from(countedCycles),
            DateTime.parse("2028-09-16T00:00:00Z"),
        )

        assertThat(verdict).isEqualTo(
            RepeatViolatorVerdict(programs = setOf(WSP_ENFORCEMENT), countedCycles = countedCycles),
        )
    }

    @Test
    fun `strikes before a 12-month gap are not counted`() {
        val history = listOf(
            cycle(WSP_ENFORCEMENT, windowEnd = now.minusMonths(26), countAsViolation = true),
            cycle(WSP_ENFORCEMENT, windowEnd = now.minusMonths(20), countAsViolation = true),
            cycle(WSP_ENFORCEMENT, windowEnd = now.minusMonths(4), countAsViolation = true),
        )

        assertThat(evaluate(history)).isNull()
    }

    @Test
    fun `Amazon strikes interleaved with MSRP strikes keep the MSRP count from resetting`() {
        val countedCycles = listOf(
            cycle(MSRP_ENFORCEMENT, windowEnd = now.minusMonths(40), countAsViolation = true),
            cycle(AMAZON_ENFORCEMENT, windowEnd = now.minusMonths(30), countAsViolation = true),
            cycle(MSRP_ENFORCEMENT, windowEnd = now.minusMonths(20), countAsViolation = true),
            cycle(AMAZON_ENFORCEMENT, windowEnd = now.minusMonths(10), countAsViolation = true),
            cycle(MSRP_ENFORCEMENT, windowEnd = now.minusDays(1), countAsViolation = true),
        )
        assertThat(evaluate(countedCycles)).isEqualTo(
            RepeatViolatorVerdict(programs = setOf(MSRP_ENFORCEMENT), countedCycles = countedCycles),
        )
    }

    @Test
    fun `remediation cycles are not strikes`() {
        val history = strikes(MSRP_ENFORCEMENT, count = 4) +
            strikes(WSP_ENFORCEMENT, count = 2) +
            strikes(OVERPRICE_REMEDIATION, count = 5) +
            strikes(UNDERPRICE_REMEDIATION, count = 5)

        assertThat(evaluate(history)).isNull()
    }

    @Test
    fun `Amazon strikes count toward the MSRP threshold`() {
        val strikes = strikes(MSRP_ENFORCEMENT, count = 3, firstDaysAgo = 1) +
            strikes(AMAZON_ENFORCEMENT, count = 2, firstDaysAgo = 2)

        assertThat(evaluate(strikes)).isEqualTo(
            RepeatViolatorVerdict(
                programs = setOf(MSRP_ENFORCEMENT),
                countedCycles = strikes.sortedBy { it.windowEnd },
            ),
        )
    }

    @Test
    fun `Amazon strikes alone below the MSRP threshold are not a repeat violator`() {
        assertThat(evaluate(strikes(AMAZON_ENFORCEMENT, count = 4) + strikes(WSP_ENFORCEMENT, count = 2))).isNull()
    }

    @Test
    fun `strikes before the cutoff are not counted`() {
        val cutoff = now.minusDays(3)
        every { settings.get(REPEAT_VIOLATOR_STRIKES_COUNT_FROM) } returns cutoff.millis
        val history = listOf(
            cycle(WSP_ENFORCEMENT, windowEnd = cutoff.minusMillis(1), countAsViolation = true),
            cycle(WSP_ENFORCEMENT, windowEnd = cutoff, countAsViolation = true),
            cycle(WSP_ENFORCEMENT, windowEnd = now.minusDays(1), countAsViolation = true),
        )

        assertThat(evaluate(history)).isNull()
    }

    @Test
    fun `strikes at or after the cutoff are counted`() {
        val cutoff = now.minusDays(10)
        every { settings.get(REPEAT_VIOLATOR_STRIKES_COUNT_FROM) } returns cutoff.millis
        val countedCycles = listOf(
            cycle(WSP_ENFORCEMENT, windowEnd = cutoff, countAsViolation = true),
            cycle(WSP_ENFORCEMENT, windowEnd = now.minusDays(5), countAsViolation = true),
            cycle(WSP_ENFORCEMENT, windowEnd = now.minusDays(1), countAsViolation = true),
        )
        val history = countedCycles + cycle(WSP_ENFORCEMENT, windowEnd = cutoff.minusDays(1), countAsViolation = true)

        assertThat(evaluate(history)).isEqualTo(
            RepeatViolatorVerdict(programs = setOf(WSP_ENFORCEMENT), countedCycles = countedCycles),
        )
    }

    @Test
    fun `both programs over their thresholds are reported with all their strikes oldest first`() {
        val wspStrikes = strikes(WSP_ENFORCEMENT, count = 3, firstDaysAgo = 2)
        val msrpStrikes = strikes(MSRP_ENFORCEMENT, count = 5, firstDaysAgo = 1)

        val verdict = evaluate(msrpStrikes + wspStrikes)

        assertThat(verdict).isEqualTo(
            RepeatViolatorVerdict(
                programs = setOf(WSP_ENFORCEMENT, MSRP_ENFORCEMENT),
                countedCycles = (wspStrikes + msrpStrikes).sortedBy { it.windowEnd },
            ),
        )
    }

    @Test
    fun `only the program over its threshold is reported and counted`() {
        val wspStrikes = strikes(WSP_ENFORCEMENT, count = 3)

        val verdict = evaluate(wspStrikes + strikes(MSRP_ENFORCEMENT, count = 4))

        assertThat(verdict).isEqualTo(
            RepeatViolatorVerdict(
                programs = setOf(WSP_ENFORCEMENT),
                countedCycles = wspStrikes.sortedBy { it.windowEnd },
            ),
        )
    }

    @Test
    fun `counts strikes for both rules below their thresholds, with Amazon strikes in the MSRP rule`() {
        val cutoff = now.minusDays(30)
        every { settings.get(REPEAT_VIOLATOR_STRIKES_COUNT_FROM) } returns cutoff.millis
        val wspStrikes = strikes(WSP_ENFORCEMENT, count = 2)
        val msrpStrikes = strikes(MSRP_ENFORCEMENT, count = 1) + strikes(AMAZON_ENFORCEMENT, count = 1)
        val history = wspStrikes + msrpStrikes + strikes(OVERPRICE_REMEDIATION, count = 2)

        val counted = evaluator.countStrikes(BrandPricingIssueHistory.from(history), now)

        assertThat(counted).containsExactly(
            RepeatViolatorStrikes(
                program = WSP_ENFORCEMENT,
                threshold = 3,
                countedPrograms = setOf(WSP_ENFORCEMENT),
                countsFrom = cutoff,
                strikes = wspStrikes,
            ),
            RepeatViolatorStrikes(
                program = MSRP_ENFORCEMENT,
                threshold = 5,
                countedPrograms = setOf(MSRP_ENFORCEMENT, AMAZON_ENFORCEMENT),
                countsFrom = cutoff,
                strikes = msrpStrikes,
            ),
        )
        assertThat(counted).noneMatch { it.isRepeatViolator }
    }

    @Test
    fun `the current count runs from the oldest counted strike, or the cutoff when there are none`() {
        val cutoff = now.minusMonths(30)
        every { settings.get(REPEAT_VIOLATOR_STRIKES_COUNT_FROM) } returns cutoff.millis
        val history = listOf(
            cycle(WSP_ENFORCEMENT, windowEnd = now.minusMonths(28), countAsViolation = true),
            cycle(WSP_ENFORCEMENT, windowEnd = now.minusMonths(14), countAsViolation = true),
            cycle(WSP_ENFORCEMENT, windowEnd = now.minusMonths(3), countAsViolation = true),
        )

        assertThat(evaluator.countStrikes(BrandPricingIssueHistory.from(history), now))
            .extracting<DateTime> { it.currentCountSince }
            .containsExactly(now.minusMonths(14), cutoff)
    }

    @Test
    fun `counts no strikes for an empty history`() {
        assertThat(evaluator.countStrikes(BrandPricingIssueHistory.from(listOf()), now))
            .extracting<Int> { it.strikes.size }
            .containsExactly(0, 0)
    }

    private fun evaluate(cycles: List<BrandPricingIssueCycle>): RepeatViolatorVerdict? =
        evaluator.evaluate(BrandPricingIssueHistory.from(cycles), now)

    private fun strikes(
        program: PricingProgram,
        count: Int,
        firstDaysAgo: Int = 1,
    ): List<BrandPricingIssueCycle> {
        return List(count) { index ->
            cycle(program, windowEnd = now.minusDays(firstDaysAgo + index * 2), countAsViolation = true)
        }
    }

    private fun cycle(
        program: PricingProgram,
        windowEnd: DateTime?,
        countAsViolation: Boolean,
    ): BrandPricingIssueCycle {
        return BrandPricingIssueCycle(
            token = Token.generate<BRAND_PRICING_ISSUE_CYCLE>(),
            brandToken = brandToken,
            program = program,
            windowStart = (windowEnd ?: now).minusDays(14),
            windowEnd = windowEnd,
            closeReason = null,
            cooldownStartsAt = windowEnd,
            actionDeadlineAt = null,
            countAsViolation = countAsViolation,
        )
    }
}
