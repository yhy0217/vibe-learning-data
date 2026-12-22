package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.ParsedRetryAfter.Form
import com.faire.catalogs.bulk_products.ParsedRetryAfter.WaitBucket
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

private const val ONE_YEAR_IN_SECONDS = 31_536_000L

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class RetryAfterHeaderParserTest {
    private val parser = RetryAfterHeaderParser(TestClock(DateTime(2026, 11, 18, 10, 0, 0, DateTimeZone.UTC)))

    @Test
    fun `parse should read whole seconds`() {
        assertThat(parser.parse("7"))
            .isEqualTo(ParsedRetryAfter(form = Form.SECONDS, seconds = 7, waitBucket = WaitBucket.UP_TO_10_SECONDS))
    }

    @Test
    fun `parse should ignore surrounding spaces`() {
        assertThat(parser.parse(" 7 "))
            .isEqualTo(ParsedRetryAfter(form = Form.SECONDS, seconds = 7, waitBucket = WaitBucket.UP_TO_10_SECONDS))
    }

    @Test
    fun `parse should read an HTTP date in the future as the seconds left until it`() {
        assertThat(parser.parse("Wed, 18 Nov 2026 10:01:30 GMT"))
            .isEqualTo(ParsedRetryAfter(form = Form.DATE, seconds = 90, waitBucket = WaitBucket.UP_TO_5_MINUTES))
    }

    @Test
    fun `parse should read an HTTP date in the past as no wait`() {
        assertThat(parser.parse("Wed, 18 Nov 2026 09:59:00 GMT"))
            .isEqualTo(ParsedRetryAfter(form = Form.DATE, seconds = 0, waitBucket = WaitBucket.ZERO))
    }

    @Test
    fun `parse should cap a very large number of seconds at one year`() {
        val expected = ParsedRetryAfter(form = Form.SECONDS, seconds = ONE_YEAR_IN_SECONDS, waitBucket = WaitBucket.OVER_5_MINUTES)

        assertThat(parser.parse("31536001")).isEqualTo(expected)
        assertThat(parser.parse("9".repeat(40))).isEqualTo(expected)
    }

    @Test
    fun `parse should cap an HTTP date far in the future at one year`() {
        assertThat(parser.parse("Fri, 18 Nov 2050 10:00:00 GMT"))
            .isEqualTo(ParsedRetryAfter(form = Form.DATE, seconds = ONE_YEAR_IN_SECONDS, waitBucket = WaitBucket.OVER_5_MINUTES))
    }

    @ParameterizedTest
    @ValueSource(strings = ["-1", "-9999999999999999999999", "", "   ", "soon", "1.5", "+5", "Thu, 18 Nov 2026 10:00:09 GMT"])
    fun `parse should mark a value that is neither whole seconds nor an HTTP date as unparseable`(header: String) {
        assertThat(parser.parse(header)).isEqualTo(ParsedRetryAfter(form = Form.UNPARSEABLE, seconds = null, waitBucket = null))
    }

    @Test
    fun `parse should mark a missing header as absent`() {
        assertThat(parser.parse(null)).isEqualTo(ParsedRetryAfter(form = Form.ABSENT, seconds = null, waitBucket = null))
    }

    @ParameterizedTest
    @CsvSource(
        "0, ZERO",
        "1, UP_TO_1_SECOND",
        "2, UP_TO_5_SECONDS",
        "5, UP_TO_5_SECONDS",
        "6, UP_TO_10_SECONDS",
        "10, UP_TO_10_SECONDS",
        "11, UP_TO_30_SECONDS",
        "30, UP_TO_30_SECONDS",
        "31, UP_TO_60_SECONDS",
        "60, UP_TO_60_SECONDS",
        "61, UP_TO_5_MINUTES",
        "300, UP_TO_5_MINUTES",
        "301, OVER_5_MINUTES",
    )
    fun `parse should bucket the wait with each upper bound inside its bucket`(seconds: Long, bucket: WaitBucket) {
        assertThat(parser.parse(seconds.toString()).waitBucket).isEqualTo(bucket)
    }
}
