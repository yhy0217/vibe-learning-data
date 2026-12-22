package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth

private val MID_JANUARY_2027 = LocalDate.of(2027, 1, 15)
private val MARCH_1_2027 = DateInterval.ofDay(LocalDate.of(2027, 3, 1))
private val MAY_2027 = DateInterval.ofMonth(YearMonth.of(2027, Month.MAY))
private val EARLY_JANUARY_2027 = DateInterval(start = LocalDate.of(2027, 1, 1), end = LocalDate.of(2027, 1, 5))
private val LATEST_ALLOWED_END = LocalDate.of(2029, 1, 15)

@TagProductArea(ProductArea.PREORDERS)
internal class PreorderShipWindowResolverTest {
    @Test
    fun `picks the first usable window in the order given`() {
        val resolution = resolve(
            PreorderDateSource.PREORDER_PLAN_EXACT_TIME to MARCH_1_2027,
            PreorderDateSource.PRODUCT_TITLE to MAY_2027,
        )

        assertThat(resolution).isEqualTo(
            ShipWindowResolution(
                outcome = found(source = PreorderDateSource.PREORDER_PLAN_EXACT_TIME, interval = MARCH_1_2027),
                skippedDates = listOf(),
            ),
        )
    }

    @Test
    fun `allows a window ending on the latest allowed day`() {
        val window = DateInterval(start = LocalDate.of(2027, 3, 1), end = LATEST_ALLOWED_END)

        val resolution = resolve(PreorderDateSource.PRODUCT_TITLE to window)

        assertThat(resolution.outcome).isEqualTo(
            found(source = PreorderDateSource.PRODUCT_TITLE, interval = window),
        )
    }

    @Test
    fun `skips a window ending after the latest allowed day and takes the next source`() {
        val resolution = resolve(
            PreorderDateSource.PRODUCT_TITLE to DateInterval(
                start = LocalDate.of(2027, 3, 1),
                end = LATEST_ALLOWED_END.plusDays(1),
            ),
            PreorderDateSource.PRODUCT_DESCRIPTION to MAY_2027,
        )

        assertThat(resolution).isEqualTo(
            ShipWindowResolution(
                outcome = found(source = PreorderDateSource.PRODUCT_DESCRIPTION, interval = MAY_2027),
                skippedDates = listOf(
                    SkippedPreorderDate(
                        source = PreorderDateSource.PRODUCT_TITLE,
                        dateType = PreorderDateType.SHIP_WINDOW,
                        reason = PreorderDateSkipReason.MORE_THAN_TWO_YEARS_OUT,
                    ),
                ),
            ),
        )
    }

    @Test
    fun `skips an ended window and takes a later upcoming one`() {
        val resolution = resolve(
            PreorderDateSource.PREORDER_PLAN_EXACT_TIME to EARLY_JANUARY_2027,
            PreorderDateSource.PRODUCT_TITLE to MAY_2027,
        )

        assertThat(resolution).isEqualTo(
            ShipWindowResolution(
                outcome = found(source = PreorderDateSource.PRODUCT_TITLE, interval = MAY_2027),
                skippedDates = listOf(
                    SkippedPreorderDate(
                        source = PreorderDateSource.PREORDER_PLAN_EXACT_TIME,
                        dateType = PreorderDateType.SHIP_WINDOW,
                        reason = PreorderDateSkipReason.ALREADY_ENDED,
                    ),
                ),
            ),
        )
    }

    @Test
    fun `counts a window ending today as upcoming`() {
        val resolution = resolve(
            PreorderDateSource.PRODUCT_TITLE to DateInterval(start = LocalDate.of(2027, 1, 1), end = MID_JANUARY_2027),
        )

        assertThat(resolution.outcome).isEqualTo(
            found(source = PreorderDateSource.PRODUCT_TITLE, interval = DateInterval.ofDay(MID_JANUARY_2027)),
        )
    }

    @Test
    fun `moves a start in the past to today and keeps the end`() {
        val resolution = resolve(
            PreorderDateSource.PRODUCT_TITLE to DateInterval(
                start = LocalDate.of(2027, 1, 1),
                end = LocalDate.of(2027, 3, 31),
            ),
        )

        assertThat(resolution.outcome).isEqualTo(
            found(
                source = PreorderDateSource.PRODUCT_TITLE,
                interval = DateInterval(start = MID_JANUARY_2027, end = LocalDate.of(2027, 3, 31)),
            ),
        )
    }

    @Test
    fun `reports no window when every window has ended`() {
        val resolution = resolve(
            PreorderDateSource.PRODUCT_TITLE to EARLY_JANUARY_2027,
            PreorderDateSource.PRODUCT_DESCRIPTION to EARLY_JANUARY_2027,
        )

        assertThat(resolution).isEqualTo(
            ShipWindowResolution(
                outcome = ShipWindowOutcome.None,
                skippedDates = listOf(
                    SkippedPreorderDate(
                        source = PreorderDateSource.PRODUCT_TITLE,
                        dateType = PreorderDateType.SHIP_WINDOW,
                        reason = PreorderDateSkipReason.ALREADY_ENDED,
                    ),
                    SkippedPreorderDate(
                        source = PreorderDateSource.PRODUCT_DESCRIPTION,
                        dateType = PreorderDateType.SHIP_WINDOW,
                        reason = PreorderDateSkipReason.ALREADY_ENDED,
                    ),
                ),
            ),
        )
    }

    @Test
    fun `reports no window when every window ends too far out`() {
        val resolution = resolve(
            PreorderDateSource.PRODUCT_TITLE to DateInterval.ofDay(LATEST_ALLOWED_END.plusDays(1)),
        )

        assertThat(resolution).isEqualTo(
            ShipWindowResolution(
                outcome = ShipWindowOutcome.None,
                skippedDates = listOf(
                    SkippedPreorderDate(
                        source = PreorderDateSource.PRODUCT_TITLE,
                        dateType = PreorderDateType.SHIP_WINDOW,
                        reason = PreorderDateSkipReason.MORE_THAN_TWO_YEARS_OUT,
                    ),
                ),
            ),
        )
    }

    @Test
    fun `reports no window when there are no windows`() {
        assertThat(resolve()).isEqualTo(
            ShipWindowResolution(outcome = ShipWindowOutcome.None, skippedDates = listOf()),
        )
    }

    private fun resolve(vararg shipWindows: Pair<PreorderDateSource, DateInterval>): ShipWindowResolution {
        return PreorderShipWindowResolver.resolve(
            shipWindows = shipWindows.map { (source, interval) ->
                ParsedPreorderShipWindow(source = source, interval = interval, textMatch = null)
            },
            today = MID_JANUARY_2027,
        )
    }

    private fun found(source: PreorderDateSource, interval: DateInterval): ShipWindowOutcome.Found {
        return ShipWindowOutcome.Found(
            shipWindow = ParsedPreorderShipWindow(source = source, interval = interval, textMatch = null),
        )
    }
}
