package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.proto.shop_integration.preorder_sync.PreorderDateKeywordList
import com.faire.settings.PreorderDateKeywordSetting.PREORDER_SYNC_ORDER_DEADLINE_KEYWORDS_BY_LANGUAGE
import com.faire.settings.PreorderDateKeywordSetting.PREORDER_SYNC_SHIP_DATE_KEYWORDS_BY_LANGUAGE
import com.faire.settings.Settings
import com.faire.shop_integration.link.brand.preorder_sync.PreorderKeywords
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PreorderDateKeywordsBuilder @Inject internal constructor(
    private val settings: Settings,
) {
    /**
     * The default date keywords from settings, every language flattened because the text's language is unknown,
     * with the brand's own preorder keywords added to the ship date keywords.
     */
    fun buildWithDefaultDateAndBrandPreorderKeywords(brandPreorderKeywords: PreorderKeywords): PreorderDateKeywords {
        return PreorderDateKeywords(
            builtInShipDateKeywords = flattenLanguages(settings.get(PREORDER_SYNC_SHIP_DATE_KEYWORDS_BY_LANGUAGE)),
            brandSuppliedPreorderKeywords = brandPreorderKeywords,
            orderDeadlineKeywords = flattenLanguages(settings.get(PREORDER_SYNC_ORDER_DEADLINE_KEYWORDS_BY_LANGUAGE)),
        )
    }

    private fun flattenLanguages(keywordsByLanguage: Map<String, PreorderDateKeywordList>): PreorderKeywords {
        return PreorderKeywords.of(keywordsByLanguage.values.flatMap { keywordList -> keywordList.keywords })
    }
}
