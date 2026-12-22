package com.faire.shipping.fulfillment.service.shipbob

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.joda.time.LocalDate
import org.junit.jupiter.api.Test
import java.util.Date

private const val DOT_NET_MAX_DATE_MILLIS = 253_402_300_799_999L
private const val ARRIVAL_MILLIS = 1_768_435_200_000L

@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobReceivingDateExtensionsTest {

    @Test
    fun `a real arrival date maps to a local date`() {
        assertThat(Date(ARRIVAL_MILLIS).toUtcLocalDateOrNullIfUnset()).isEqualTo(LocalDate(2026, 1, 15))
    }

    @Test
    fun `the DateTime MaxValue sentinel maps to null`() {
        assertThat(Date(DOT_NET_MAX_DATE_MILLIS).toUtcLocalDateOrNullIfUnset()).isNull()
    }

    @Test
    fun `a MaxValue truncated to whole seconds still maps to null`() {
        assertThat(Date(DOT_NET_MAX_DATE_MILLIS - 999L).toUtcLocalDateOrNullIfUnset()).isNull()
    }

    @Test
    fun `a far future but genuine date is preserved`() {
        val farFuture = DateTime(2099, 12, 31, 0, 0, DateTimeZone.UTC)

        assertThat(Date(farFuture.millis).toUtcLocalDateOrNullIfUnset()).isEqualTo(LocalDate(2099, 12, 31))
    }

    @Test
    fun `the epoch is preserved`() {
        assertThat(Date(0L).toUtcLocalDateOrNullIfUnset()).isEqualTo(LocalDate(1970, 1, 1))
    }
}
