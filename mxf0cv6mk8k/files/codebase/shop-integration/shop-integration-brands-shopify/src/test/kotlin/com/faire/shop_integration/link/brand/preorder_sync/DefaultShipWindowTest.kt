package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.link.brand.preorder_sync.PreorderMissingShipWindowFallback.DefaultShipWindow
import com.faire.shop_integration.link.brand.preorder_sync.date.DateInterval
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate

private val MID_JANUARY_2027 = LocalDate.of(2027, 1, 15)

@TagProductArea(ProductArea.PREORDERS)
internal class DefaultShipWindowTest {
    @Test
    fun `starts the window the configured days after today and ends it the window days after the start`() {
        val defaultShipWindow = DefaultShipWindow(startDaysAfterBecomingPreorder = 14, windowDays = 7)

        assertThat(defaultShipWindow.shipWindowStartingFrom(MID_JANUARY_2027)).isEqualTo(
            DateInterval(start = LocalDate.of(2027, 1, 29), end = LocalDate.of(2027, 2, 5)),
        )
    }
}
