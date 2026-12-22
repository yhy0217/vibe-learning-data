package com.faire.layout.brand_page

import com.faire.search.filters.SearchFilterKeys

private const val WINDOW_KEY_PREFIX = "${SearchFilterKeys.NEW_ARRIVALS_KEY}|"

internal fun String.isNewArrivalsTabKey(): Boolean =
    this == SearchFilterKeys.NEW_ARRIVALS_KEY || startsWith(WINDOW_KEY_PREFIX)
