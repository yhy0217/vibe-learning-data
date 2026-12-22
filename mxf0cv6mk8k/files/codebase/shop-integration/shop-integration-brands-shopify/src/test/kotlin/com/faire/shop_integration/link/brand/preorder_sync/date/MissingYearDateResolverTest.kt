package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth

private val MID_JANUARY_2027 = LocalDate.of(2027, 1, 15)
private val MID_DECEMBER_2027 = LocalDate.of(2027, 12, 15)
private val DECEMBER_7_2026 = LocalDate.of(2026, 12, 7)
private val JANUARY_7_2027 = LocalDate.of(2027, 1, 7)

@TagProductArea(ProductArea.PREORDERS)
internal class MissingYearDateResolverTest {
    @ParameterizedTest
    @MethodSource("daysWithoutYear")
    fun `places a day in the most recent occurrence of the current or previous month, otherwise the next`(
        month: Month,
        day: Int,
        today: LocalDate,
        expected: LocalDate,
    ) {
        val interval = MissingYearDateResolver.resolveDateForMonthAndDayWithoutYear(
            month = month,
            day = day,
            today = today,
        )

        assertThat(interval).isEqualTo(DateInterval.ofDay(expected))
    }

    @ParameterizedTest
    @MethodSource("monthsWithoutYear")
    fun `places a whole month in the most recent occurrence of the current or previous month, otherwise the next`(
        month: Month,
        today: LocalDate,
        expected: YearMonth,
    ) {
        val interval = MissingYearDateResolver.resolveDateForMonthWithoutDayAndYear(month = month, today = today)

        assertThat(interval).isEqualTo(DateInterval.ofMonth(expected))
    }

    @ParameterizedTest
    @ValueSource(ints = [29, 30])
    fun `finds no day that does not exist in the inferred year`(day: Int) {
        val interval = MissingYearDateResolver.resolveDateForMonthAndDayWithoutYear(
            month = Month.FEBRUARY,
            day = day,
            today = MID_JANUARY_2027,
        )

        assertThat(interval).isNull()
    }

    @Test
    fun `places February 29 in next year when the month has passed and next year is a leap year`() {
        val interval = MissingYearDateResolver.resolveDateForMonthAndDayWithoutYear(
            month = Month.FEBRUARY,
            day = 29,
            today = MID_DECEMBER_2027,
        )

        assertThat(interval).isEqualTo(DateInterval.ofDay(LocalDate.of(2028, 2, 29)))
    }

    companion object {
        @JvmStatic
        fun daysWithoutYear(): List<Arguments> {
            return listOf(
                Arguments.of(Month.DECEMBER, 3, DECEMBER_7_2026, LocalDate.of(2026, 12, 3)),
                Arguments.of(Month.DECEMBER, 31, DECEMBER_7_2026, LocalDate.of(2026, 12, 31)),
                Arguments.of(Month.NOVEMBER, 30, DECEMBER_7_2026, LocalDate.of(2026, 11, 30)),
                Arguments.of(Month.OCTOBER, 15, DECEMBER_7_2026, LocalDate.of(2027, 10, 15)),
                Arguments.of(Month.JANUARY, 1, DECEMBER_7_2026, LocalDate.of(2027, 1, 1)),
                Arguments.of(Month.AUGUST, 20, DECEMBER_7_2026, LocalDate.of(2027, 8, 20)),
                Arguments.of(Month.DECEMBER, 3, JANUARY_7_2027, LocalDate.of(2026, 12, 3)),
                Arguments.of(Month.JANUARY, 1, JANUARY_7_2027, LocalDate.of(2027, 1, 1)),
                Arguments.of(Month.NOVEMBER, 30, JANUARY_7_2027, LocalDate.of(2027, 11, 30)),
                Arguments.of(Month.JANUARY, 31, LocalDate.of(2027, 2, 10), LocalDate.of(2027, 1, 31)),
            )
        }

        @JvmStatic
        fun monthsWithoutYear(): List<Arguments> {
            return listOf(
                Arguments.of(Month.DECEMBER, DECEMBER_7_2026, YearMonth.of(2026, Month.DECEMBER)),
                Arguments.of(Month.NOVEMBER, DECEMBER_7_2026, YearMonth.of(2026, Month.NOVEMBER)),
                Arguments.of(Month.OCTOBER, DECEMBER_7_2026, YearMonth.of(2027, Month.OCTOBER)),
                Arguments.of(Month.MARCH, DECEMBER_7_2026, YearMonth.of(2027, Month.MARCH)),
                Arguments.of(Month.DECEMBER, JANUARY_7_2027, YearMonth.of(2026, Month.DECEMBER)),
                Arguments.of(Month.JANUARY, JANUARY_7_2027, YearMonth.of(2027, Month.JANUARY)),
                Arguments.of(Month.MARCH, MID_JANUARY_2027, YearMonth.of(2027, Month.MARCH)),
            )
        }
    }
}
