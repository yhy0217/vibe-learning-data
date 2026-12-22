package com.faire.catalogs.pricing_parity.issue_cycle

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.OVERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.UNDERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycle
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueHistory
import com.faire.catalogs.pricing_parity.issue_cycle.service.isEnforcement
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@TagProductArea(ProductArea.PRICING_PARITY)
internal class BrandPricingIssueHistoryTest {
    private val now = DateTime.parse("2026-06-15T12:00:00Z")
    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `empty history is eligible for every program`() {
        val history = BrandPricingIssueHistory.from(listOf())

        with(history) {
            assertThat(current).isNull()
            assertThat(past).isEmpty()
            assertThat(getCurrentProgram()).isNull()
            assertThat(blockedPrograms(now)).isEmpty()
            assertThat(cooldownExpirations(now)).isEmpty()
        }
        assertThat(PricingProgram.entries).allSatisfy { program ->
            assertThat(history.isEligibleFor(program, now)).isTrue()
            assertThat(history.violationsFor(setOf(program), now)).isEmpty()
        }
    }

    @Test
    fun `open cycle blocks every program including the open one`() {
        val openCycle = cycle(program = WSP_ENFORCEMENT, windowEnd = null)
        val history = BrandPricingIssueHistory.from(listOf(openCycle))

        with(history) {
            assertThat(current).isEqualTo(openCycle)
            assertThat(past).isEmpty()
            assertThat(getCurrentProgram()).isEqualTo(WSP_ENFORCEMENT)
            assertThat(blockedPrograms(now)).isEqualTo(PricingProgram.entries.toSet())
            assertThat(cooldownExpirations(now)).isEmpty()
        }
        assertThat(PricingProgram.entries).allSatisfy { program ->
            assertThat(history.isEligibleFor(program, now)).isFalse()
        }
    }

    @Test
    fun `from splits the open cycle into current and the rest into past`() {
        val openCycle = cycle(program = MSRP_ENFORCEMENT, windowEnd = null)
        val closedCycle = cycle(program = WSP_ENFORCEMENT, windowEnd = now.minusDays(10))
        val history = BrandPricingIssueHistory.from(listOf(closedCycle, openCycle))

        with(history) {
            assertThat(current).isEqualTo(openCycle)
            assertThat(past).containsExactly(closedCycle)
        }
    }

    @Test
    fun `closed enforcement uses 90 day cooldown for enforcement and 30 for non-enforcement`() {
        val origin = now.minusDays(45)
        val history = BrandPricingIssueHistory.from(
            listOf(
                cycle(
                    program = WSP_ENFORCEMENT,
                    windowEnd = origin,
                    cooldownStartsAt = origin,
                ),
            ),
        )

        with(history) {
            assertThat(isEligibleFor(WSP_ENFORCEMENT, now)).isFalse()
            assertThat(isEligibleFor(MSRP_ENFORCEMENT, now)).isFalse()
            assertThat(isEligibleFor(AMAZON_ENFORCEMENT, now)).isFalse()
            assertThat(isEligibleFor(OVERPRICE_REMEDIATION, now)).isTrue()
            assertThat(isEligibleFor(UNDERPRICE_REMEDIATION, now)).isTrue()
            assertThat(blockedPrograms(now)).containsExactlyInAnyOrder(
                WSP_ENFORCEMENT,
                MSRP_ENFORCEMENT,
                AMAZON_ENFORCEMENT,
            )
            assertThat(cooldownExpirations(now)).isEqualTo(
                mapOf(
                    WSP_ENFORCEMENT to origin.plusDays(90),
                    MSRP_ENFORCEMENT to origin.plusDays(90),
                    AMAZON_ENFORCEMENT to origin.plusDays(90),
                ),
            )
        }
    }

    @Test
    fun `closed enforcement is eligible for every program once 90 days have elapsed`() {
        val origin = now.minusDays(90)
        val history = BrandPricingIssueHistory.from(
            listOf(
                cycle(
                    program = MSRP_ENFORCEMENT,
                    windowEnd = origin,
                    cooldownStartsAt = origin,
                ),
            ),
        )

        assertThat(PricingProgram.entries).allSatisfy { program ->
            assertThat(history.isEligibleFor(program, now)).isTrue()
        }
        with(history) {
            assertThat(blockedPrograms(now)).isEmpty()
            assertThat(cooldownExpirations(now)).isEmpty()
        }
    }

    @Test
    fun `closed non-enforcement uses 30 day cooldown for every program`() {
        val origin = now.minusDays(20)
        val history = BrandPricingIssueHistory.from(
            listOf(
                cycle(
                    program = OVERPRICE_REMEDIATION,
                    windowEnd = origin,
                    cooldownStartsAt = origin,
                ),
            ),
        )

        assertThat(PricingProgram.entries).allSatisfy { program ->
            assertThat(history.isEligibleFor(program, now)).isFalse()
        }
        assertThat(history.blockedPrograms(now)).isEqualTo(PricingProgram.entries.toSet())
        assertThat(history.cooldownExpirations(now)).isEqualTo(
            mapOf(
                WSP_ENFORCEMENT to origin.plusDays(30),
                MSRP_ENFORCEMENT to origin.plusDays(30),
                AMAZON_ENFORCEMENT to origin.plusDays(30),
                OVERPRICE_REMEDIATION to origin.plusDays(30),
                UNDERPRICE_REMEDIATION to origin.plusDays(30),
            ),
        )
    }

    @Test
    fun `closed non-enforcement is eligible for every program once 30 days have elapsed`() {
        val origin = now.minusDays(30)
        val history = BrandPricingIssueHistory.from(
            listOf(
                cycle(
                    program = UNDERPRICE_REMEDIATION,
                    windowEnd = origin,
                    cooldownStartsAt = origin,
                ),
            ),
        )

        assertThat(PricingProgram.entries).allSatisfy { program ->
            assertThat(history.isEligibleFor(program, now)).isTrue()
        }
        with(history) {
            assertThat(blockedPrograms(now)).isEmpty()
            assertThat(cooldownExpirations(now)).isEmpty()
        }
    }

    @Test
    fun `null cooldown stamp does not block eligibility`() {
        val history = BrandPricingIssueHistory.from(
            listOf(
                cycle(
                    program = WSP_ENFORCEMENT,
                    windowEnd = now.minusDays(5),
                    cooldownStartsAt = null,
                ),
            ),
        )

        assertThat(PricingProgram.entries).allSatisfy { program ->
            assertThat(history.isEligibleFor(program, now)).isTrue()
        }
        with(history) {
            assertThat(blockedPrograms(now)).isEmpty()
            assertThat(cooldownExpirations(now)).isEmpty()
        }
    }

    @Test
    fun `eligibility uses the latest non-null cooldown stamp on past cycles`() {
        val olderOrigin = now.minusDays(80)
        val newerOrigin = now.minusDays(10)
        val history = BrandPricingIssueHistory.from(
            listOf(
                cycle(
                    program = WSP_ENFORCEMENT,
                    windowEnd = olderOrigin,
                    cooldownStartsAt = olderOrigin,
                ),
                cycle(
                    program = OVERPRICE_REMEDIATION,
                    windowEnd = newerOrigin,
                    cooldownStartsAt = newerOrigin,
                ),
            ),
        )

        assertThat(PricingProgram.entries).allSatisfy { program ->
            assertThat(history.isEligibleFor(program, now)).isFalse()
        }
        assertThat(history.cooldownExpirations(now).values).containsOnly(newerOrigin.plusDays(30))
    }

    @Test
    fun `violations ignore open and immaterial cycles and those in other programs`() {
        val history = BrandPricingIssueHistory.from(
            listOf(
                cycle(program = WSP_ENFORCEMENT, windowEnd = null, countAsViolation = true),
                cycle(program = WSP_ENFORCEMENT, windowEnd = now.minusDays(7), countAsViolation = false),
                cycle(program = WSP_ENFORCEMENT, windowEnd = now.minusDays(10), countAsViolation = true),
                cycle(program = MSRP_ENFORCEMENT, windowEnd = now.minusDays(3), countAsViolation = true),
            ),
        )

        assertThat(history.violationsFor(setOf(WSP_ENFORCEMENT), now).map { it.windowEnd })
            .containsExactly(now.minusDays(10))
        assertThat(history.violationsFor(setOf(MSRP_ENFORCEMENT), now).map { it.windowEnd })
            .containsExactly(now.minusDays(3))
    }

    @Test
    fun `violations keep counting while no gap between them reaches 12 months`() {
        val januaryStrike = DateTime.parse("2027-01-15T00:00:00Z")
        val novemberStrike = DateTime.parse("2027-11-15T00:00:00Z")
        val septemberStrike = DateTime.parse("2028-09-15T00:00:00Z")
        val history = BrandPricingIssueHistory.from(
            listOf(januaryStrike, novemberStrike, septemberStrike).map { windowEnd ->
                cycle(program = WSP_ENFORCEMENT, windowEnd = windowEnd, countAsViolation = true)
            },
        )

        assertThat(history.violationsFor(setOf(WSP_ENFORCEMENT), septemberStrike.plusDays(1)).map { it.windowEnd })
            .containsExactly(januaryStrike, novemberStrike, septemberStrike)
    }

    @Test
    fun `a gap of 12 months between violations resets the count`() {
        val history = BrandPricingIssueHistory.from(
            listOf(
                cycle(program = WSP_ENFORCEMENT, windowEnd = now.minusMonths(30), countAsViolation = true),
                cycle(program = WSP_ENFORCEMENT, windowEnd = now.minusMonths(18), countAsViolation = true),
                cycle(program = WSP_ENFORCEMENT, windowEnd = now.minusMonths(6), countAsViolation = true),
            ),
        )

        assertThat(history.violationsFor(setOf(WSP_ENFORCEMENT), now).map { it.windowEnd })
            .containsExactly(now.minusMonths(6))
    }

    @Test
    fun `a violation older than 12 months still counts when no 12-month gap follows it`() {
        val history = BrandPricingIssueHistory.from(
            listOf(
                cycle(program = WSP_ENFORCEMENT, windowEnd = now.minusMonths(19), countAsViolation = true),
                cycle(program = WSP_ENFORCEMENT, windowEnd = now.minusMonths(8), countAsViolation = true),
                cycle(program = WSP_ENFORCEMENT, windowEnd = now.minusMonths(2), countAsViolation = true),
            ),
        )

        assertThat(history.violationsFor(setOf(WSP_ENFORCEMENT), now).map { it.windowEnd })
            .containsExactly(now.minusMonths(19), now.minusMonths(8), now.minusMonths(2))
    }

    @Test
    fun `no violation in the last 12 months resets the count`() {
        val history = BrandPricingIssueHistory.from(
            listOf(
                cycle(program = WSP_ENFORCEMENT, windowEnd = now.minusMonths(14), countAsViolation = true),
                cycle(program = WSP_ENFORCEMENT, windowEnd = now.minusMonths(12), countAsViolation = true),
            ),
        )

        assertThat(history.violationsFor(setOf(WSP_ENFORCEMENT), now)).isEmpty()
    }

    @Test
    fun `a gap just under 12 months does not reset the count`() {
        val history = BrandPricingIssueHistory.from(
            listOf(
                cycle(program = WSP_ENFORCEMENT, windowEnd = now.minusMonths(15).plusDays(1), countAsViolation = true),
                cycle(program = WSP_ENFORCEMENT, windowEnd = now.minusMonths(3), countAsViolation = true),
            ),
        )

        assertThat(history.violationsFor(setOf(WSP_ENFORCEMENT), now).map { it.windowEnd })
            .containsExactly(now.minusMonths(15).plusDays(1), now.minusMonths(3))
    }

    @Test
    fun `violations in any of the given programs break a gap`() {
        val history = BrandPricingIssueHistory.from(
            listOf(
                cycle(program = MSRP_ENFORCEMENT, windowEnd = now.minusMonths(22), countAsViolation = true),
                cycle(program = AMAZON_ENFORCEMENT, windowEnd = now.minusMonths(11), countAsViolation = true),
                cycle(program = MSRP_ENFORCEMENT, windowEnd = now.minusMonths(1), countAsViolation = true),
            ),
        )

        assertThat(history.violationsFor(setOf(MSRP_ENFORCEMENT, AMAZON_ENFORCEMENT), now).map { it.windowEnd })
            .containsExactly(now.minusMonths(22), now.minusMonths(11), now.minusMonths(1))
        assertThat(history.violationsFor(setOf(MSRP_ENFORCEMENT), now).map { it.windowEnd })
            .containsExactly(now.minusMonths(1))
    }

    @ParameterizedTest
    @EnumSource(
        value = PricingProgram::class,
        names = ["WSP_ENFORCEMENT", "MSRP_ENFORCEMENT", "AMAZON_ENFORCEMENT"],
    )
    fun `enforcement programs are enforcement`(program: PricingProgram) {
        assertThat(cycle(program = program, windowEnd = now.minusDays(1)).isEnforcement()).isTrue()
    }

    @ParameterizedTest
    @EnumSource(
        value = PricingProgram::class,
        names = ["WSP_ENFORCEMENT", "MSRP_ENFORCEMENT", "AMAZON_ENFORCEMENT"],
        mode = EnumSource.Mode.EXCLUDE,
    )
    fun `non-enforcement programs are not enforcement`(program: PricingProgram) {
        assertThat(cycle(program = program, windowEnd = now.minusDays(1)).isEnforcement()).isFalse()
    }

    private fun cycle(
        program: PricingProgram,
        windowEnd: DateTime?,
        cooldownStartsAt: DateTime? = windowEnd,
        countAsViolation: Boolean = false,
        windowStart: DateTime = (windowEnd ?: now).minusDays(14),
    ): BrandPricingIssueCycle {
        return BrandPricingIssueCycle(
            token = Token.generate<BRAND_PRICING_ISSUE_CYCLE>(),
            brandToken = brandToken,
            program = program,
            windowStart = windowStart,
            windowEnd = windowEnd,
            closeReason = null,
            cooldownStartsAt = cooldownStartsAt,
            actionDeadlineAt = null,
            countAsViolation = countAsViolation,
        )
    }
}
