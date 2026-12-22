package com.faire.shop_integration.link.brand.preorder_sync.date

internal enum class PreorderDateType {
    SHIP_WINDOW,
    ORDER_DEADLINE,
}

/** Why a preorder date read from a signal field was not used. */
internal enum class PreorderDateSkipReason {
    NO_DATE_KEYWORD,
    CONFLICTING_DATES,
    MORE_THAN_TWO_YEARS_OUT,
    ALREADY_ENDED,
    AFTER_SHIP_WINDOW_START,
    RANGE_END_BEFORE_START,
}
