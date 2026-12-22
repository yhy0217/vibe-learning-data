package com.faire.layout.samples

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SAMPLES)
internal class MonthlySampleRequestCounterTest {
    @Test
    fun `counts requests created from the first instant of the current UTC month`() {
        val clock = TestClock(utc(2026, 10, 23, 13, 0, 0))

        val count = MonthlySampleRequestCounter.countCreatedThisMonth(
            createdAts = listOf(
                utc(2026, 9, 30, 23, 59, 59),
                utc(2026, 10, 1, 0, 0, 0),
                utc(2026, 10, 22, 8, 0, 0),
            ),
            clock = clock,
        )

        assertThat(count).isEqualTo(2)
    }

    @Test
    fun `requests from the previous month stop counting at the start of the next month`() {
        val octoberRequests = listOf(utc(2026, 10, 1, 0, 0, 0), utc(2026, 10, 31, 23, 59, 59))

        val countOnLastSecondOfOctober = MonthlySampleRequestCounter.countCreatedThisMonth(
            createdAts = octoberRequests,
            clock = TestClock(utc(2026, 10, 31, 23, 59, 59)),
        )
        val countOnFirstInstantOfNovember = MonthlySampleRequestCounter.countCreatedThisMonth(
            createdAts = octoberRequests,
            clock = TestClock(utc(2026, 11, 1, 0, 0, 0)),
        )

        assertThat(countOnLastSecondOfOctober).isEqualTo(2)
        assertThat(countOnFirstInstantOfNovember).isEqualTo(0)
    }

    @Test
    fun `month boundary is UTC regardless of the zone a request time is expressed in`() {
        val newYork = DateTimeZone.forID("America/New_York")
        val clock = TestClock(utc(2026, 10, 23, 13, 0, 0))

        val count = MonthlySampleRequestCounter.countCreatedThisMonth(
            createdAts = listOf(
                DateTime(2026, 9, 30, 20, 0, 0, newYork),
                DateTime(2026, 9, 30, 19, 59, 59, newYork),
            ),
            clock = clock,
        )

        assertThat(count).isEqualTo(1)
    }

    @Test
    fun `requests without a created time are not counted`() {
        val clock = TestClock(utc(2026, 10, 23, 13, 0, 0))

        val count = MonthlySampleRequestCounter.countCreatedThisMonth(
            createdAts = listOf(null, null, null, utc(2026, 10, 2, 0, 0, 0)),
            clock = clock,
        )

        assertThat(count).isEqualTo(1)
    }

    private fun utc(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int): DateTime {
        return DateTime(year, month, day, hour, minute, second, DateTimeZone.UTC)
    }
}
