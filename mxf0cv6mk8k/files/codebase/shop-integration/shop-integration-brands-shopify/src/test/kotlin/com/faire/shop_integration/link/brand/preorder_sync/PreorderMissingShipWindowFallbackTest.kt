package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.link.brand.preorder_sync.PreorderMissingShipWindowHandling.DEFAULT_SHIP_WINDOW
import com.faire.shop_integration.link.brand.preorder_sync.PreorderMissingShipWindowHandling.IMPORT_AS_DRAFT
import com.faire.shop_integration.link.brand.preorder_sync.PreorderOrderDeadline.AVAILABLE_TO_SHIP_AT_SHIP_WINDOW_START
import com.faire.shop_integration.link.brand.preorder_sync.PreorderOrderDeadline.UNPUBLISH_AT_SHIP_WINDOW_START
import com.faire.shop_integration.link.brand.preorder_sync.PreorderOrderDeadline.UNPUBLISH_DAYS_BEFORE_SHIP_WINDOW_START
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val START_DAYS = 30
private const val WINDOW_DAYS = 14
private const val DEADLINE_DAYS_BEFORE = 7

@TagProductArea(ProductArea.PREORDERS)
internal class PreorderMissingShipWindowFallbackTest {
    @Test
    fun `import as draft ignores the default ship window and order deadline`() {
        val fallback = from(missingShipWindowHandling = IMPORT_AS_DRAFT, orderDeadline = UNPUBLISH_AT_SHIP_WINDOW_START)

        assertThat(fallback).isEqualTo(PreorderMissingShipWindowFallback.ImportAsDraft)
    }

    @Test
    fun `default ship window with any configured order deadline`() {
        assertThat(from(orderDeadline = AVAILABLE_TO_SHIP_AT_SHIP_WINDOW_START)).isEqualTo(defaultShipWindow())
        assertThat(from(orderDeadline = UNPUBLISH_AT_SHIP_WINDOW_START)).isEqualTo(defaultShipWindow())
        assertThat(
            from(
                orderDeadline = UNPUBLISH_DAYS_BEFORE_SHIP_WINDOW_START,
                orderDeadlineDaysBeforeShipWindow = DEADLINE_DAYS_BEFORE,
            ),
        ).isEqualTo(defaultShipWindow())
    }

    @Test
    fun `no missing ship window handling is not configured`() {
        assertThat(from(missingShipWindowHandling = null))
            .isEqualTo(PreorderMissingShipWindowFallback.FallbackNotConfigured)
    }

    @Test
    fun `default ship window without start days is not configured`() {
        assertThat(from(defaultShipWindowStartDaysAfterBecomingPreorder = null))
            .isEqualTo(PreorderMissingShipWindowFallback.FallbackNotConfigured)
    }

    @Test
    fun `default ship window without an end starts and ends on the start day`() {
        assertThat(from(defaultShipWindowEndDaysAfterStart = null))
            .isEqualTo(defaultShipWindow(windowDays = 0))
    }

    @Test
    fun `default ship window without an order deadline is not configured`() {
        assertThat(from(orderDeadline = null)).isEqualTo(PreorderMissingShipWindowFallback.FallbackNotConfigured)
    }

    @Test
    fun `order deadline days before the ship window start without days is not configured`() {
        val fallback = from(
            orderDeadline = UNPUBLISH_DAYS_BEFORE_SHIP_WINDOW_START,
            orderDeadlineDaysBeforeShipWindow = null,
        )

        assertThat(fallback).isEqualTo(PreorderMissingShipWindowFallback.FallbackNotConfigured)
    }

    private fun from(
        missingShipWindowHandling: PreorderMissingShipWindowHandling? = DEFAULT_SHIP_WINDOW,
        defaultShipWindowStartDaysAfterBecomingPreorder: Int? = START_DAYS,
        defaultShipWindowEndDaysAfterStart: Int? = WINDOW_DAYS,
        orderDeadline: PreorderOrderDeadline? = AVAILABLE_TO_SHIP_AT_SHIP_WINDOW_START,
        orderDeadlineDaysBeforeShipWindow: Int? = null,
    ): PreorderMissingShipWindowFallback {
        return PreorderMissingShipWindowFallback.from(
            missingShipWindowHandling = missingShipWindowHandling,
            defaultShipWindowStartDaysAfterBecomingPreorder = defaultShipWindowStartDaysAfterBecomingPreorder,
            defaultShipWindowEndDaysAfterStart = defaultShipWindowEndDaysAfterStart,
            orderDeadline = orderDeadline,
            orderDeadlineDaysBeforeShipWindow = orderDeadlineDaysBeforeShipWindow,
        )
    }

    private fun defaultShipWindow(
        windowDays: Int = WINDOW_DAYS,
    ): PreorderMissingShipWindowFallback.DefaultShipWindow {
        return PreorderMissingShipWindowFallback.DefaultShipWindow(
            startDaysAfterBecomingPreorder = START_DAYS,
            windowDays = windowDays,
        )
    }
}
