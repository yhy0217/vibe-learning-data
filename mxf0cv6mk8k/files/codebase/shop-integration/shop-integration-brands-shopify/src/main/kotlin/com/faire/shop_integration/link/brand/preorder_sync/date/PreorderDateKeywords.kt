package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.shop_integration.link.brand.preorder_sync.PreorderKeywords

internal enum class PreorderDateKeywordType {
    SHIP_DATE,
    ORDER_DEADLINE,
}

internal enum class PreorderDateKeywordOrigin {
    BUILT_IN_SHIP_DATE_KEYWORDS,
    BUILT_IN_ORDER_DEADLINE_KEYWORDS,
    BRAND_SUPPLIED_PREORDER_KEYWORDS,
}

/**
 * The keyword sets the text date parser matches against. Built per brand by [PreorderDateKeywordsBuilder]. Ship dates
 * follow the built-in ship date keywords or the brand's own preorder keywords; [orderDeadlineKeywords] are built in.
 */
internal data class PreorderDateKeywords(
    val builtInShipDateKeywords: PreorderKeywords,
    val brandSuppliedPreorderKeywords: PreorderKeywords,
    val orderDeadlineKeywords: PreorderKeywords,
) {
    val shipDateKeywords: PreorderKeywords = builtInShipDateKeywords + brandSuppliedPreorderKeywords

    fun originOf(compactKeyword: String): PreorderDateKeywordOrigin = when (compactKeyword) {
        in orderDeadlineKeywords.compactKeywords -> PreorderDateKeywordOrigin.BUILT_IN_ORDER_DEADLINE_KEYWORDS
        in builtInShipDateKeywords.compactKeywords -> PreorderDateKeywordOrigin.BUILT_IN_SHIP_DATE_KEYWORDS
        else -> PreorderDateKeywordOrigin.BRAND_SUPPLIED_PREORDER_KEYWORDS
    }
}
