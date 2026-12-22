package com.faire.catalogs.products.preorder

import com.faire.catalogs.products.preorder.service.ExpiredPreorderDeactivationCalculator
import com.faire.catalogs.products.preorder.service.OptionLevelDeactivationAction.CONVERT_TO_IMMEDIATE
import com.faire.catalogs.products.preorder.service.OptionLevelDeactivationAction.NO_CHANGE
import com.faire.catalogs.products.preorder.service.OptionLevelDeactivationAction.UNPUBLISH
import com.faire.catalogs.products.preorder.service.ProductLevelDeactivationAction
import com.faire.common.DateTimes
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test

private val NOW = DateTime(2020, 1, 11, 12, 0, DateTimeZone.UTC)

private val NOV_17_11_30_PM_PACIFIC = DateTime(2026, 11, 17, 23, 30, DateTimes.PACIFIC_TIMEZONE)
private val NOV_18_12_30_AM_PACIFIC = DateTime(2026, 11, 18, 0, 30, DateTimes.PACIFIC_TIMEZONE)
private val NOV_18_11_30_PM_PACIFIC = DateTime(2026, 11, 18, 23, 30, DateTimes.PACIFIC_TIMEZONE)
private val NOV_19_12_30_AM_PACIFIC = DateTime(2026, 11, 19, 0, 30, DateTimes.PACIFIC_TIMEZONE)

private val NOV_17_STORED = storedPreorderDate(2026, 11, 17)
private val NOV_18_STORED = storedPreorderDate(2026, 11, 18)

@TagProductArea(ProductArea.PREORDERS)
internal class ExpiredPreorderDeactivationCalculatorTest {

    @Test
    fun `stopSellingAtDeactivationCutoff is the UTC start of the Pacific date`() {
        assertThat(ExpiredPreorderDeactivationCalculator.stopSellingAtDeactivationCutoff(NOV_17_11_30_PM_PACIFIC))
            .isEqualTo(DateTime(2026, 11, 17, 0, 0, DateTimeZone.UTC))
        assertThat(ExpiredPreorderDeactivationCalculator.stopSellingAtDeactivationCutoff(NOV_18_12_30_AM_PACIFIC))
            .isEqualTo(DateTime(2026, 11, 18, 0, 0, DateTimeZone.UTC))
    }

    @Test
    fun `expectedShipDateConversionCutoff is the UTC start of the day after the Pacific date`() {
        assertThat(ExpiredPreorderDeactivationCalculator.expectedShipDateConversionCutoff(NOV_17_11_30_PM_PACIFIC))
            .isEqualTo(DateTime(2026, 11, 18, 0, 0, DateTimeZone.UTC))
        assertThat(ExpiredPreorderDeactivationCalculator.expectedShipDateConversionCutoff(NOV_18_12_30_AM_PACIFIC))
            .isEqualTo(DateTime(2026, 11, 19, 0, 0, DateTimeZone.UTC))
    }

    @Test
    fun `isPastStopSellingAt is false on the stopSellingAt date in Pacific and true once that day ends`() {
        assertThat(ExpiredPreorderDeactivationCalculator.isPastStopSellingAt(NOV_18_STORED, NOV_18_12_30_AM_PACIFIC))
            .isFalse()
        assertThat(ExpiredPreorderDeactivationCalculator.isPastStopSellingAt(NOV_18_STORED, NOV_18_11_30_PM_PACIFIC))
            .isFalse()
        assertThat(ExpiredPreorderDeactivationCalculator.isPastStopSellingAt(NOV_18_STORED, NOV_19_12_30_AM_PACIFIC))
            .isTrue()
    }

    @Test
    fun `isPastStopSellingAt is true when stopSellingAt was yesterday in Pacific`() {
        assertThat(ExpiredPreorderDeactivationCalculator.isPastStopSellingAt(NOV_17_STORED, NOV_18_12_30_AM_PACIFIC))
            .isTrue()
    }

    @Test
    fun `isPastStopSellingAt is false when stopSellingAt is unset`() {
        assertThat(ExpiredPreorderDeactivationCalculator.isPastStopSellingAt(null, NOV_18_12_30_AM_PACIFIC)).isFalse()
    }

    @Test
    fun `isOptionPastExpiration is true once the ship date starts in Pacific when stopSellingAt is unset`() {
        assertThat(
            ExpiredPreorderDeactivationCalculator.isOptionPastExpiration(
                expectedShipDate = NOV_18_STORED,
                expectedShipWindowDays = null,
                stopSellingAt = null,
                now = NOV_17_11_30_PM_PACIFIC,
            ),
        ).isFalse()
        assertThat(
            ExpiredPreorderDeactivationCalculator.isOptionPastExpiration(
                expectedShipDate = NOV_18_STORED,
                expectedShipWindowDays = null,
                stopSellingAt = null,
                now = NOV_18_12_30_AM_PACIFIC,
            ),
        ).isTrue()
    }

    @Test
    fun `isOptionPastExpiration is false when the ship window ends today but stopSellingAt is today`() {
        assertThat(
            ExpiredPreorderDeactivationCalculator.isOptionPastExpiration(
                expectedShipDate = NOV_18_STORED,
                expectedShipWindowDays = 0,
                stopSellingAt = NOV_18_STORED,
                now = NOV_18_12_30_AM_PACIFIC,
            ),
        ).isFalse()
    }

    @Test
    fun `isOptionPastExpiration is true when stopSellingAt was yesterday in Pacific`() {
        assertThat(
            ExpiredPreorderDeactivationCalculator.isOptionPastExpiration(
                expectedShipDate = NOV_18_STORED.plusDays(10),
                expectedShipWindowDays = 0,
                stopSellingAt = NOV_17_STORED,
                now = NOV_18_12_30_AM_PACIFIC,
            ),
        ).isTrue()
    }

    @Test
    fun `determineProductLevelAction converts to immediate on the ship window end date in Pacific`() {
        assertThat(
            ExpiredPreorderDeactivationCalculator.determineProductLevelAction(
                keepActivePastOrderByDate = true,
                expectedShipDate = NOV_18_STORED.minusDays(3),
                expectedShipWindowDays = 3,
                now = NOV_17_11_30_PM_PACIFIC,
            ),
        ).isEqualTo(ProductLevelDeactivationAction.SKIP_FUTURE_SHIP_WINDOW_END)
        assertThat(
            ExpiredPreorderDeactivationCalculator.determineProductLevelAction(
                keepActivePastOrderByDate = true,
                expectedShipDate = NOV_18_STORED.minusDays(3),
                expectedShipWindowDays = 3,
                now = NOV_18_12_30_AM_PACIFIC,
            ),
        ).isEqualTo(ProductLevelDeactivationAction.CONVERT_TO_IMMEDIATE)
    }

    @Test
    fun `determineOptionLevelAction converts to immediate on the ship date in Pacific`() {
        assertThat(
            ExpiredPreorderDeactivationCalculator.determineOptionLevelAction(
                hasStopSellingAt = false,
                orderabilityType = PREORDER,
                expectedShipDate = NOV_18_STORED,
                expectedShipWindowDays = null,
                now = NOV_17_11_30_PM_PACIFIC,
            ),
        ).isEqualTo(NO_CHANGE)
        assertThat(
            ExpiredPreorderDeactivationCalculator.determineOptionLevelAction(
                hasStopSellingAt = false,
                orderabilityType = PREORDER,
                expectedShipDate = NOV_18_STORED,
                expectedShipWindowDays = null,
                now = NOV_18_12_30_AM_PACIFIC,
            ),
        ).isEqualTo(CONVERT_TO_IMMEDIATE)
    }

    @Test
    fun `isOptionPastExpiration is false when ship window end and stopSellingAt are both in the future`() {
        assertThat(
            ExpiredPreorderDeactivationCalculator.isOptionPastExpiration(
                expectedShipDate = NOW.plusDays(5),
                expectedShipWindowDays = 10,
                stopSellingAt = NOW.plusDays(20),
                now = NOW,
            ),
        ).isFalse()
    }

    @Test
    fun `isOptionPastExpiration is true when ship window end is in the past`() {
        assertThat(
            ExpiredPreorderDeactivationCalculator.isOptionPastExpiration(
                expectedShipDate = NOW.minusDays(10),
                expectedShipWindowDays = 5,
                stopSellingAt = null,
                now = NOW,
            ),
        ).isTrue()
    }

    @Test
    fun `isOptionPastExpiration is true when stopSellingAt is in the past regardless of ship window`() {
        assertThat(
            ExpiredPreorderDeactivationCalculator.isOptionPastExpiration(
                expectedShipDate = NOW.plusDays(20),
                expectedShipWindowDays = 20,
                stopSellingAt = NOW.minusDays(1),
                now = NOW,
            ),
        ).isTrue()
    }

    @Test
    fun `isOptionPastExpiration is false when neither ship window nor stopSellingAt are set`() {
        assertThat(
            ExpiredPreorderDeactivationCalculator.isOptionPastExpiration(
                expectedShipDate = null,
                expectedShipWindowDays = null,
                stopSellingAt = null,
                now = NOW,
            ),
        ).isFalse()
    }

    @Test
    fun `determineProductLevelAction unpublishes when keepActivePastOrderByDate is false`() {
        assertThat(
            ExpiredPreorderDeactivationCalculator.determineProductLevelAction(
                keepActivePastOrderByDate = false,
                expectedShipDate = NOW.plusDays(30),
                expectedShipWindowDays = 30,
                now = NOW,
            ),
        ).isEqualTo(ProductLevelDeactivationAction.UNPUBLISH)
    }

    @Test
    fun `determineProductLevelAction skips when keepActivePastOrderByDate is true and ship window end is in the future`() {
        assertThat(
            ExpiredPreorderDeactivationCalculator.determineProductLevelAction(
                keepActivePastOrderByDate = true,
                expectedShipDate = NOW.plusDays(10),
                expectedShipWindowDays = 60,
                now = NOW,
            ),
        ).isEqualTo(ProductLevelDeactivationAction.SKIP_FUTURE_SHIP_WINDOW_END)
    }

    @Test
    fun `determineProductLevelAction converts to immediate when keepActivePastOrderByDate is true and ship window end has passed`() {
        assertThat(
            ExpiredPreorderDeactivationCalculator.determineProductLevelAction(
                keepActivePastOrderByDate = true,
                expectedShipDate = NOW.minusDays(10),
                expectedShipWindowDays = 5,
                now = NOW,
            ),
        ).isEqualTo(ProductLevelDeactivationAction.CONVERT_TO_IMMEDIATE)
    }

    @Test
    fun `determineProductLevelAction converts to immediate when keepActivePastOrderByDate is true and expectedShipDate is unset`() {
        assertThat(
            ExpiredPreorderDeactivationCalculator.determineProductLevelAction(
                keepActivePastOrderByDate = true,
                expectedShipDate = null,
                expectedShipWindowDays = 5,
                now = NOW,
            ),
        ).isEqualTo(ProductLevelDeactivationAction.CONVERT_TO_IMMEDIATE)
    }

    @Test
    fun `determineOptionLevelAction unpublishes when the option has a stopSellingAt`() {
        assertThat(
            ExpiredPreorderDeactivationCalculator.determineOptionLevelAction(
                hasStopSellingAt = true,
                orderabilityType = PREORDER,
                expectedShipDate = NOW.plusDays(30),
                expectedShipWindowDays = 30,
                now = NOW,
            ),
        ).isEqualTo(UNPUBLISH)
    }

    @Test
    fun `determineOptionLevelAction unpublishes when the option is not PREORDER`() {
        assertThat(
            ExpiredPreorderDeactivationCalculator.determineOptionLevelAction(
                hasStopSellingAt = false,
                orderabilityType = IMMEDIATE,
                expectedShipDate = null,
                expectedShipWindowDays = null,
                now = NOW,
            ),
        ).isEqualTo(UNPUBLISH)
    }

    @Test
    fun `determineOptionLevelAction keeps no change when PREORDER with no stopSellingAt and ship window end in the future`() {
        assertThat(
            ExpiredPreorderDeactivationCalculator.determineOptionLevelAction(
                hasStopSellingAt = false,
                orderabilityType = PREORDER,
                expectedShipDate = NOW.plusDays(5),
                expectedShipWindowDays = 60,
                now = NOW,
            ),
        ).isEqualTo(NO_CHANGE)
    }

    @Test
    fun `determineOptionLevelAction converts to immediate when PREORDER with no stopSellingAt and ship window end has passed`() {
        assertThat(
            ExpiredPreorderDeactivationCalculator.determineOptionLevelAction(
                hasStopSellingAt = false,
                orderabilityType = PREORDER,
                expectedShipDate = NOW.minusDays(20),
                expectedShipWindowDays = 5,
                now = NOW,
            ),
        ).isEqualTo(CONVERT_TO_IMMEDIATE)
    }

    @Test
    fun `determineOptionLevelAction converts to immediate when PREORDER with no stopSellingAt and expectedShipDate is unset`() {
        assertThat(
            ExpiredPreorderDeactivationCalculator.determineOptionLevelAction(
                hasStopSellingAt = false,
                orderabilityType = PREORDER,
                expectedShipDate = null,
                expectedShipWindowDays = 5,
                now = NOW,
            ),
        ).isEqualTo(CONVERT_TO_IMMEDIATE)
    }
}

private fun storedPreorderDate(year: Int, month: Int, day: Int): DateTime {
    return DateTime(year, month, day, 12, 59, 59, DateTimeZone.UTC)
}
