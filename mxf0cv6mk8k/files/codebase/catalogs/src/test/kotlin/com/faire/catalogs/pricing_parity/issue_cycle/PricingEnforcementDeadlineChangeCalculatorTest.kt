package com.faire.catalogs.pricing_parity.issue_cycle

import com.faire.catalogs.pricing_parity.issue_cycle.service.PricingEnforcementDeadlineChangeCalculator
import com.faire.catalogs.pricing_parity.issue_cycle.service.PricingEnforcementDeadlineChangeDecision
import com.faire.catalogs.pricing_parity.issue_cycle.service.PricingEnforcementDeadlineChangeDecision.Change
import com.faire.catalogs.pricing_parity.issue_cycle.service.PricingEnforcementDeadlineChangeDecision.Rejected
import com.faire.catalogs.pricing_parity.issue_cycle.service.PricingEnforcementDeadlineChangeDecision.Unchanged
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private val NOW = DateTime.parse("2026-10-13T12:00:00.000Z")
private val ORIGINAL_DEADLINE_AT = NOW.plusDays(3)

@TagProductArea(ProductArea.PRICING_PARITY)
internal class PricingEnforcementDeadlineChangeCalculatorTest {
    @Test
    fun `extending past the current deadline records the current deadline as previous`() {
        val currentDeadlineAt = NOW.plusDays(5)
        val requestedDeadlineAt = NOW.plusDays(14)

        val decision = decide(currentDeadlineAt = currentDeadlineAt, requestedDeadlineAt = requestedDeadlineAt)

        assertThat(decision).isEqualTo(
            Change(previousDeadlineAt = currentDeadlineAt, newDeadlineAt = requestedDeadlineAt),
        )
    }

    @Test
    fun `shortening to exactly the original deadline is a change`() {
        val currentDeadlineAt = NOW.plusDays(10)

        val decision = decide(currentDeadlineAt = currentDeadlineAt, requestedDeadlineAt = ORIGINAL_DEADLINE_AT)

        assertThat(decision).isEqualTo(
            Change(previousDeadlineAt = currentDeadlineAt, newDeadlineAt = ORIGINAL_DEADLINE_AT),
        )
    }

    @Test
    fun `shortening below the original deadline is rejected`() {
        val decision = decide(
            currentDeadlineAt = NOW.plusDays(10),
            requestedDeadlineAt = ORIGINAL_DEADLINE_AT.minusSeconds(1),
        )

        assertThat(decision).isEqualTo(Rejected("The new deadline can't be earlier than the original deadline"))
    }

    @Test
    fun `requesting the current deadline is unchanged`() {
        val currentDeadlineAt = NOW.plusDays(5)

        val decision = decide(currentDeadlineAt = currentDeadlineAt, requestedDeadlineAt = currentDeadlineAt)

        assertThat(decision).isEqualTo(Unchanged)
    }

    @Test
    fun `a current deadline at now has passed even when the requested date matches it`() {
        val decision = decide(
            originalDeadlineAt = NOW,
            currentDeadlineAt = NOW,
            requestedDeadlineAt = NOW,
        )

        assertThat(decision).isEqualTo(Rejected("The deadline has passed, so it can't be changed"))
    }

    @Test
    fun `extending 36 minutes before the current deadline is a change`() {
        val currentDeadlineAt = NOW.plusMinutes(36)
        val requestedDeadlineAt = NOW.plusDays(7)

        val decision = decide(
            originalDeadlineAt = currentDeadlineAt,
            currentDeadlineAt = currentDeadlineAt,
            requestedDeadlineAt = requestedDeadlineAt,
        )

        assertThat(decision).isEqualTo(
            Change(previousDeadlineAt = currentDeadlineAt, newDeadlineAt = requestedDeadlineAt),
        )
    }

    @Test
    fun `extending exactly 35 minutes before the current deadline is rejected`() {
        val currentDeadlineAt = NOW.plusMinutes(35)

        val decision = decide(
            originalDeadlineAt = currentDeadlineAt,
            currentDeadlineAt = currentDeadlineAt,
            requestedDeadlineAt = NOW.plusDays(7),
        )

        assertThat(decision).isEqualTo(
            Rejected("The deadline is 35 minutes or less away, so it can no longer be changed"),
        )
    }

    @Test
    fun `extending 34 minutes before the current deadline is rejected`() {
        val currentDeadlineAt = NOW.plusMinutes(34)

        val decision = decide(
            originalDeadlineAt = currentDeadlineAt,
            currentDeadlineAt = currentDeadlineAt,
            requestedDeadlineAt = NOW.plusDays(7),
        )

        assertThat(decision).isEqualTo(
            Rejected("The deadline is 35 minutes or less away, so it can no longer be changed"),
        )
    }

    @Test
    fun `a requested date at now is rejected`() {
        val decision = decide(
            originalDeadlineAt = NOW.minusDays(1),
            currentDeadlineAt = NOW.plusDays(5),
            requestedDeadlineAt = NOW,
        )

        assertThat(decision).isEqualTo(Rejected("The new deadline must be in the future"))
    }

    @Test
    fun `extending to exactly one year after the current deadline is a change`() {
        val currentDeadlineAt = NOW.plusDays(5)
        val requestedDeadlineAt = currentDeadlineAt.plusYears(1)

        val decision = decide(currentDeadlineAt = currentDeadlineAt, requestedDeadlineAt = requestedDeadlineAt)

        assertThat(decision).isEqualTo(
            Change(previousDeadlineAt = currentDeadlineAt, newDeadlineAt = requestedDeadlineAt),
        )
    }

    @Test
    fun `extending past one year after the current deadline is rejected`() {
        val currentDeadlineAt = NOW.plusDays(5)

        val decision = decide(
            currentDeadlineAt = currentDeadlineAt,
            requestedDeadlineAt = currentDeadlineAt.plusYears(1).plusDays(1),
        )

        assertThat(decision).isEqualTo(
            Rejected("The new deadline can't be more than 1 year after the current deadline"),
        )
    }

    @Test
    fun `an absurdly far deadline is rejected`() {
        val decision = decide(
            currentDeadlineAt = NOW.plusDays(5),
            requestedDeadlineAt = DateTime(9_000_000_000_000_000_000L),
        )

        assertThat(decision).isEqualTo(
            Rejected("The new deadline can't be more than 1 year after the current deadline"),
        )
    }

    @Test
    fun `the allowed range runs from the original deadline to one year after the current one`() {
        val currentDeadlineAt = NOW.plusDays(10)

        val range = PricingEnforcementDeadlineChangeCalculator.allowedRange(
            now = NOW,
            currentDeadlineAt = currentDeadlineAt,
            originalDeadlineAt = ORIGINAL_DEADLINE_AT,
        )

        assertThat(range).isEqualTo(ORIGINAL_DEADLINE_AT..currentDeadlineAt.plusYears(1))
    }

    @Test
    fun `the allowed range starts a second after now once the original deadline has passed, and accepts its start`() {
        val currentDeadlineAt = NOW.plusDays(10)
        val originalDeadlineAt = NOW.minusDays(2)

        val range = PricingEnforcementDeadlineChangeCalculator.allowedRange(
            now = NOW.plusMillis(400),
            currentDeadlineAt = currentDeadlineAt,
            originalDeadlineAt = originalDeadlineAt,
        )
        val decision = PricingEnforcementDeadlineChangeCalculator.decide(
            now = NOW.plusMillis(400),
            currentDeadlineAt = currentDeadlineAt,
            originalDeadlineAt = originalDeadlineAt,
            requestedDeadlineAt = range!!.start,
        )

        assertThat(range).isEqualTo(NOW.plusSeconds(1)..currentDeadlineAt.plusYears(1))
        assertThat(decision).isEqualTo(Change(previousDeadlineAt = currentDeadlineAt, newDeadlineAt = NOW.plusSeconds(1)))
    }

    @Test
    fun `there is no allowed range 35 minutes or less before the current deadline`() {
        val range = PricingEnforcementDeadlineChangeCalculator.allowedRange(
            now = NOW,
            currentDeadlineAt = NOW.plusMinutes(35),
            originalDeadlineAt = NOW.minusDays(2),
        )

        assertThat(range).isNull()
    }

    private fun decide(
        currentDeadlineAt: DateTime,
        requestedDeadlineAt: DateTime,
        originalDeadlineAt: DateTime = ORIGINAL_DEADLINE_AT,
    ): PricingEnforcementDeadlineChangeDecision = PricingEnforcementDeadlineChangeCalculator.decide(
        now = NOW,
        currentDeadlineAt = currentDeadlineAt,
        originalDeadlineAt = originalDeadlineAt,
        requestedDeadlineAt = requestedDeadlineAt,
    )
}
