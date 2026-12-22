package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.shop_integration.link.brand.preorder_sync.date.DateInterval
import java.time.LocalDate

internal sealed interface PreorderMissingShipWindowFallback {
    data object ImportAsDraft : PreorderMissingShipWindowFallback

    /**
     * The brand's preorder sync settings don't specify a missing ship window fallback, so the product is created as a
     * draft preorder with no dates, the same as [ImportAsDraft]. This covers:
     * - no missing ship window handling chosen;
     * - a default ship window chosen without its start days;
     * - a default ship window chosen with no order deadline, or with days before the ship window start but no days.
     */
    data object FallbackNotConfigured : PreorderMissingShipWindowFallback

    /**
     * The window's order deadline comes from the brand's [PreorderOrderDeadlineRule], like any other ship window.
     *
     * @param windowDays 0 when the brand gave no ship window end, so the window starts and ends on the start day.
     */
    data class DefaultShipWindow(
        val startDaysAfterBecomingPreorder: Int,
        val windowDays: Int,
    ) : PreorderMissingShipWindowFallback {
        /** The default window for an option that becomes a preorder on [today]. */
        fun shipWindowStartingFrom(today: LocalDate): DateInterval {
            val start = today.plusDays(startDaysAfterBecomingPreorder.toLong())
            return DateInterval(start = start, end = start.plusDays(windowDays.toLong()))
        }
    }

    companion object {
        /**
         * Returns [FallbackNotConfigured] when the brand's preorder sync settings don't specify a fallback; see its
         * KDoc for the cases.
         */
        fun from(
            missingShipWindowHandling: PreorderMissingShipWindowHandling?,
            defaultShipWindowStartDaysAfterBecomingPreorder: Int?,
            defaultShipWindowEndDaysAfterStart: Int?,
            orderDeadline: PreorderOrderDeadline?,
            orderDeadlineDaysBeforeShipWindow: Int?,
        ): PreorderMissingShipWindowFallback {
            return when (missingShipWindowHandling) {
                PreorderMissingShipWindowHandling.IMPORT_AS_DRAFT -> ImportAsDraft
                PreorderMissingShipWindowHandling.DEFAULT_SHIP_WINDOW -> {
                    val startDays = defaultShipWindowStartDaysAfterBecomingPreorder ?: return FallbackNotConfigured
                    PreorderOrderDeadlineRule.from(orderDeadline, orderDeadlineDaysBeforeShipWindow)
                        ?: return FallbackNotConfigured
                    DefaultShipWindow(
                        startDaysAfterBecomingPreorder = startDays,
                        windowDays = defaultShipWindowEndDaysAfterStart ?: 0,
                    )
                }
                null -> FallbackNotConfigured
            }
        }
    }
}
