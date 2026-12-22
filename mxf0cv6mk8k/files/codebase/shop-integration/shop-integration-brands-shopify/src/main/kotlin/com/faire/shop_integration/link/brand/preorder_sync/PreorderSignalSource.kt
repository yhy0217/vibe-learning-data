package com.faire.shop_integration.link.brand.preorder_sync

internal enum class PreorderSignalSource {
    PREORDER_APP,
    TITLE,
    DESCRIPTION,
    TAGS,
    THEME_TEMPLATE,
    OTHER,
    ;

    val usesKeywords: Boolean
        get() = this in PREORDER_SIGNALS_WITH_KEYWORDS

    val canContainPreorderDates: Boolean
        get() = this != OTHER
}

private val PREORDER_SIGNALS_WITH_KEYWORDS = setOf(
    PreorderSignalSource.TITLE,
    PreorderSignalSource.DESCRIPTION,
    PreorderSignalSource.TAGS,
    PreorderSignalSource.THEME_TEMPLATE,
)
