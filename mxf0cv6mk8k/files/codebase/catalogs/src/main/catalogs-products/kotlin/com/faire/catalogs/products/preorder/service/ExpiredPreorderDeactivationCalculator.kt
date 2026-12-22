package com.faire.catalogs.products.preorder.service

import com.faire.catalogs.products.preorder.ExpiredProductPreorderDateJobHandler
import com.faire.common.DateTimes
import com.faire.proto.data.ProductOption.OrderabilityType
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.joda.time.LocalDate

internal enum class ProductLevelDeactivationAction {
    UNPUBLISH,
    SKIP_FUTURE_SHIP_WINDOW_END,
    CONVERT_TO_IMMEDIATE,
}

internal enum class OptionLevelDeactivationAction {
    NO_CHANGE,
    CONVERT_TO_IMMEDIATE,
    UNPUBLISH,
}

/**
 * Pure date-math decisions for [ExpiredProductPreorderDateJobHandler], extracted so the branching
 * that determines what happens to an expired preorderable product/option can be unit tested
 * without a database or Guice injector.
 *
 * Preorder dates are stored as instants on their UTC calendar date, and transitions follow the day in
 * Pacific time (America/Los_Angeles, PST/PDT): a ship window converts to IMMEDIATE at the start of its
 * end date, and a stopSellingAt unpublishes at the end of its date.
 */
internal object ExpiredPreorderDeactivationCalculator {

    fun stopSellingAtDeactivationCutoff(now: DateTime): DateTime {
        return pacificToday(now).toDateTimeAtStartOfDay(DateTimeZone.UTC)
    }

    fun expectedShipDateConversionCutoff(now: DateTime): DateTime {
        return pacificToday(now).plusDays(1).toDateTimeAtStartOfDay(DateTimeZone.UTC)
    }

    fun isPastStopSellingAt(stopSellingAt: DateTime?, now: DateTime): Boolean {
        return stopSellingAt != null && stopSellingAt.storedDate().isBefore(pacificToday(now))
    }

    fun isOptionPastExpiration(
        expectedShipDate: DateTime?,
        expectedShipWindowDays: Int?,
        stopSellingAt: DateTime?,
        now: DateTime,
    ): Boolean {
        val shipWindowEndDate = shipWindowEndDate(expectedShipDate, expectedShipWindowDays)
        val isShipWindowOver = shipWindowEndDate != null && !shipWindowEndDate.isAfter(pacificToday(now))
        return (stopSellingAt == null && isShipWindowOver) || isPastStopSellingAt(stopSellingAt, now)
    }

    fun determineProductLevelAction(
        keepActivePastOrderByDate: Boolean,
        expectedShipDate: DateTime?,
        expectedShipWindowDays: Int?,
        now: DateTime,
    ): ProductLevelDeactivationAction {
        if (!keepActivePastOrderByDate) {
            return ProductLevelDeactivationAction.UNPUBLISH
        }

        return if (isShipWindowInFuture(expectedShipDate, expectedShipWindowDays, now)) {
            ProductLevelDeactivationAction.SKIP_FUTURE_SHIP_WINDOW_END
        } else {
            ProductLevelDeactivationAction.CONVERT_TO_IMMEDIATE
        }
    }

    fun determineOptionLevelAction(
        hasStopSellingAt: Boolean,
        orderabilityType: OrderabilityType?,
        expectedShipDate: DateTime?,
        expectedShipWindowDays: Int?,
        now: DateTime,
    ): OptionLevelDeactivationAction {
        if (hasStopSellingAt || orderabilityType != PREORDER) {
            return OptionLevelDeactivationAction.UNPUBLISH
        }

        return if (isShipWindowInFuture(expectedShipDate, expectedShipWindowDays, now)) {
            OptionLevelDeactivationAction.NO_CHANGE
        } else {
            OptionLevelDeactivationAction.CONVERT_TO_IMMEDIATE
        }
    }

    private fun isShipWindowInFuture(expectedShipDate: DateTime?, expectedShipWindowDays: Int?, now: DateTime): Boolean {
        return shipWindowEndDate(expectedShipDate, expectedShipWindowDays)?.isAfter(pacificToday(now)) == true
    }

    private fun shipWindowEndDate(expectedShipDate: DateTime?, expectedShipWindowDays: Int?): LocalDate? {
        return expectedShipDate?.storedDate()?.plusDays(expectedShipWindowDays ?: 0)
    }

    private fun pacificToday(now: DateTime): LocalDate = now.withZone(DateTimes.PACIFIC_TIMEZONE).toLocalDate()

    private fun DateTime.storedDate(): LocalDate = withZone(DateTimeZone.UTC).toLocalDate()
}
