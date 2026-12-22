package com.faire.shop_integration.link.brand.preorder_sync.date

internal enum class PreorderDateSource {
    PREORDER_PLAN_EXACT_TIME,
    PRODUCT_TAGS,
    VARIANT_OPTION_VALUES,
    PRODUCT_TITLE,
    PRODUCT_DESCRIPTION,
    PREORDER_PLAN_NAME,
    TEMPLATE_SUFFIX,
    BRAND_DEFAULT,
    BRAND_DEADLINE_RULE,
    ;

    companion object {
        /**
         * Dates from sources earlier in the list will be used over dates from sources later in the list.
         */
        val SHIP_WINDOW_SOURCES_ORDERED_BY_PRECEDENCE: List<PreorderDateSource> = listOf(
            PREORDER_PLAN_EXACT_TIME,
            PRODUCT_TAGS,
            VARIANT_OPTION_VALUES,
            PRODUCT_TITLE,
            PRODUCT_DESCRIPTION,
            PREORDER_PLAN_NAME,
            TEMPLATE_SUFFIX,
        )
    }
}

internal data class SkippedPreorderDate(
    val source: PreorderDateSource,
    val dateType: PreorderDateType?,
    val reason: PreorderDateSkipReason,
    val candidate: DateInterval? = null,
)

/**
 * The highest precedence ship window and order deadline found on the product option preorder signal fields
 */
internal data class PreorderSignalDates(
    val shipWindows: List<ParsedPreorderShipWindow>,
    val orderDeadline: ParsedPreorderDeadlineDate?,
    val skippedDates: List<SkippedPreorderDate>,
)
