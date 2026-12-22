package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth

@TagProductArea(ProductArea.PREORDERS)
internal class DateIntervalTest {
    @Test
    fun `builds a one-day interval for a day that exists`() {
        val interval = DateInterval.ofDayOrNull(year = 2028, month = Month.FEBRUARY, day = 29)

        assertThat(interval).isEqualTo(DateInterval.ofDay(LocalDate.of(2028, 2, 29)))
    }

    @ParameterizedTest
    @ValueSource(ints = [29, 30])
    fun `builds no interval for a day that does not exist`(day: Int) {
        assertThat(DateInterval.ofDayOrNull(year = 2027, month = Month.FEBRUARY, day = day)).isNull()
    }

    @Test
    fun `a month interval runs from the first to the last day of the month`() {
        val interval = DateInterval.ofMonth(YearMonth.of(2027, Month.APRIL))

        with(interval) {
            assertThat(start).isEqualTo(LocalDate.of(2027, 4, 1))
            assertThat(end).isEqualTo(LocalDate.of(2027, 4, 30))
            assertThat(days).isEqualTo(29)
        }
    }

    @Test
    fun `a one-day interval lasts zero days`() {
        assertThat(DateInterval.ofDay(LocalDate.of(2027, 3, 1)).days).isEqualTo(0)
    }

    @Test
    fun `ends on or after the day it ends and every day before`() {
        val interval = DateInterval(start = LocalDate.of(2027, 3, 1), end = LocalDate.of(2027, 3, 10))

        with(interval) {
            assertThat(endsOnOrAfter(LocalDate.of(2027, 3, 9))).isTrue()
            assertThat(endsOnOrAfter(LocalDate.of(2027, 3, 10))).isTrue()
            assertThat(endsOnOrAfter(LocalDate.of(2027, 3, 11))).isFalse()
        }
    }

    @Test
    fun `moves a start in the past up to the given day`() {
        val interval = DateInterval(start = LocalDate.of(2027, 3, 1), end = LocalDate.of(2027, 3, 10))

        assertThat(interval.startingNoEarlierThan(LocalDate.of(2027, 3, 5)))
            .isEqualTo(DateInterval(start = LocalDate.of(2027, 3, 5), end = LocalDate.of(2027, 3, 10)))
    }

    @Test
    fun `keeps a start that is not in the past`() {
        val interval = DateInterval(start = LocalDate.of(2027, 3, 5), end = LocalDate.of(2027, 3, 10))

        assertThat(interval.startingNoEarlierThan(LocalDate.of(2027, 3, 1))).isEqualTo(interval)
    }
}
