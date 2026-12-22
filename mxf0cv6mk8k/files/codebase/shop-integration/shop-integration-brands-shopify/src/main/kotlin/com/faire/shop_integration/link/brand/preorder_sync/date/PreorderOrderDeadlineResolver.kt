package com.faire.shop_integration.link.brand.preorder_sync.date

import java.time.LocalDate

internal data class OrderDeadlineResolution(
    val orderDeadline: ParsedPreorderDeadlineDate?,
    val skipReason: PreorderDateSkipReason?,
)

internal object PreorderOrderDeadlineResolver {
    /**
     * [brandOrderDeadline] is the deadline the brand's preorder sync settings give [shipWindow], used only when the
     * text has no deadline.
     */
    fun resolve(
        textOrderDeadline: ParsedPreorderDeadlineDate?,
        shipWindow: DateInterval,
        brandOrderDeadline: LocalDate?,
    ): OrderDeadlineResolution {
        if (textOrderDeadline == null) {
            return OrderDeadlineResolution(
                orderDeadline = brandOrderDeadline?.let { date ->
                    ParsedPreorderDeadlineDate(
                        source = PreorderDateSource.BRAND_DEADLINE_RULE,
                        date = date,
                        textMatch = null,
                    )
                },
                skipReason = null,
            )
        }
        if (textOrderDeadline.date.isAfter(shipWindow.start)) {
            return OrderDeadlineResolution(
                orderDeadline = ParsedPreorderDeadlineDate(
                    source = textOrderDeadline.source,
                    date = shipWindow.start,
                    textMatch = null,
                ),
                skipReason = PreorderDateSkipReason.AFTER_SHIP_WINDOW_START,
            )
        }
        return OrderDeadlineResolution(orderDeadline = textOrderDeadline, skipReason = null)
    }
}
