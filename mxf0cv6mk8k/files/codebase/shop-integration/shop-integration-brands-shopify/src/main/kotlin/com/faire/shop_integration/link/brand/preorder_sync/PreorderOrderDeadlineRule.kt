package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.shop_integration.link.brand.preorder_sync.date.DateInterval
import java.time.LocalDate

/**
 * The brand's order deadline from its preorder sync settings. It applies to every preorder ship window whose Shopify
 * text gives no order deadline, whether the window was read from Shopify or is the brand's default window, and
 * whatever the brand chose for products with no ship window.
 *
 * @param daysBeforeShipWindowStart null means no order deadline; 0 means the ship window start.
 */
internal data class PreorderOrderDeadlineRule(val daysBeforeShipWindowStart: Int?) {
    fun orderDeadlineFor(shipWindow: DateInterval): LocalDate? =
        daysBeforeShipWindowStart?.let { days -> shipWindow.start.minusDays(days.toLong()) }

    companion object {
        val NO_DEADLINE = PreorderOrderDeadlineRule(daysBeforeShipWindowStart = null)

        /**
         * Returns null when the settings don't specify a deadline: no deadline chosen, or days before the ship window
         * start chosen without the days.
         */
        fun from(
            orderDeadline: PreorderOrderDeadline?,
            orderDeadlineDaysBeforeShipWindow: Int?,
        ): PreorderOrderDeadlineRule? {
            return when (orderDeadline) {
                PreorderOrderDeadline.AVAILABLE_TO_SHIP_AT_SHIP_WINDOW_START -> NO_DEADLINE
                PreorderOrderDeadline.UNPUBLISH_AT_SHIP_WINDOW_START -> PreorderOrderDeadlineRule(0)
                PreorderOrderDeadline.UNPUBLISH_DAYS_BEFORE_SHIP_WINDOW_START ->
                    orderDeadlineDaysBeforeShipWindow?.let { days -> PreorderOrderDeadlineRule(days) }
                null -> null
            }
        }
    }
}
