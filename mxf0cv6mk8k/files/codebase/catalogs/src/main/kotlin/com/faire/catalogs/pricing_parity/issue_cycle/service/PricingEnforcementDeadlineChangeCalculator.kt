package com.faire.catalogs.pricing_parity.issue_cycle.service

import com.faire.catalogs.pricing_parity.issue_cycle.service.PricingEnforcementDeadlineChangeDecision.Change
import com.faire.catalogs.pricing_parity.issue_cycle.service.PricingEnforcementDeadlineChangeDecision.Rejected
import com.faire.catalogs.pricing_parity.issue_cycle.service.PricingEnforcementDeadlineChangeDecision.Unchanged
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.joda.time.DateTime

private const val DEADLINE_PASSED_MESSAGE = "The deadline has passed, so it can't be changed"
private const val CHANGE_CUTOFF_MINUTES_BEFORE_DEADLINE = 35
private const val DEADLINE_TOO_CLOSE_MESSAGE =
    "The deadline is $CHANGE_CUTOFF_MINUTES_BEFORE_DEADLINE minutes or less away, so it can no longer be changed"
private const val REQUESTED_DEADLINE_NOT_IN_FUTURE_MESSAGE = "The new deadline must be in the future"
private const val REQUESTED_DEADLINE_BEFORE_ORIGINAL_MESSAGE =
    "The new deadline can't be earlier than the original deadline"
private const val MAX_EXTENSION_YEARS = 1
private const val REQUESTED_DEADLINE_TOO_FAR_MESSAGE =
    "The new deadline can't be more than $MAX_EXTENSION_YEARS year after the current deadline"

@TagProductArea(ProductArea.PRICING_PARITY)
internal object PricingEnforcementDeadlineChangeCalculator {
    fun decide(
        now: DateTime,
        currentDeadlineAt: DateTime,
        originalDeadlineAt: DateTime,
        requestedDeadlineAt: DateTime,
    ): PricingEnforcementDeadlineChangeDecision {
        if (!currentDeadlineAt.isAfter(now)) return Rejected(DEADLINE_PASSED_MESSAGE)
        val range = allowedRange(now, currentDeadlineAt, originalDeadlineAt)
            ?: return Rejected(DEADLINE_TOO_CLOSE_MESSAGE)
        return when {
            requestedDeadlineAt.isEqual(currentDeadlineAt) -> Unchanged
            requestedDeadlineAt.isBefore(range.start) -> Rejected(
                if (requestedDeadlineAt.isAfter(now) && requestedDeadlineAt.isBefore(originalDeadlineAt)) {
                    REQUESTED_DEADLINE_BEFORE_ORIGINAL_MESSAGE
                } else {
                    REQUESTED_DEADLINE_NOT_IN_FUTURE_MESSAGE
                },
            )
            requestedDeadlineAt.isAfter(range.endInclusive) -> Rejected(REQUESTED_DEADLINE_TOO_FAR_MESSAGE)
            else -> Change(previousDeadlineAt = currentDeadlineAt, newDeadlineAt = requestedDeadlineAt)
        }
    }

    /**
     * The range [decide] accepts a new deadline from, or null once the current deadline can no longer change. It starts
     * no earlier than the first whole second after now, since a new deadline must be in the future.
     */
    fun allowedRange(
        now: DateTime,
        currentDeadlineAt: DateTime,
        originalDeadlineAt: DateTime,
    ): ClosedRange<DateTime>? {
        if (!currentDeadlineAt.minusMinutes(CHANGE_CUTOFF_MINUTES_BEFORE_DEADLINE).isAfter(now)) return null
        val earliestFutureAt = now.withMillisOfSecond(0).plusSeconds(1)
        return maxOf(earliestFutureAt, originalDeadlineAt)..currentDeadlineAt.plusYears(MAX_EXTENSION_YEARS)
    }
}
