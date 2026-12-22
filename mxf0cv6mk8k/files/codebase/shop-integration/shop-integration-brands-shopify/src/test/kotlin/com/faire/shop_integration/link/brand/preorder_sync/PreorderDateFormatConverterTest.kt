package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate

@TagProductArea(ProductArea.PREORDERS)
internal class PreorderDateFormatConverterTest {
    @Test
    fun `converts a day to epoch millis at catalogs' preorder time of day in UTC`() {
        assertThat(PreorderDateFormatConverter.toEpochMillis(LocalDate.of(2027, 3, 1)))
            .isEqualTo(Instant.parse("2027-03-01T12:59:59Z").toEpochMilli())
    }
}
