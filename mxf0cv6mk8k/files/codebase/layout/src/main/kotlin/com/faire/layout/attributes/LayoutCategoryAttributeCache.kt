package com.faire.layout.attributes

import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.localization.LocaleKey
import com.faire.search.attributes.FilterableAttributeCategoryCache
import com.faire.taxonomy.CategoryAttributeCache
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutCategoryAttributeCache @Inject constructor(
    private val filterableAttributeCategoryCache: FilterableAttributeCategoryCache,
) : CategoryAttributeCache {
    override fun getAttributeData(
        categoryPathIdentifiers: List<String>,
        localeKey: LocaleKey,
        isProductSearch: Boolean,
        attributesToFilterOut: List<Token<TAXONOMY_ATTRIBUTE>>?,
    ): CategoryAttributeCache.CategoryAttributeData {
        return filterableAttributeCategoryCache.getAttributeData(
            categoryPathIdentifiers = categoryPathIdentifiers.toSet(),
            localeKey = localeKey,
            isProductSearch = isProductSearch,
            attributeTokensToFilterOut = attributesToFilterOut?.toSet(),
        )
    }

    override fun getAttributeSlugData(
        categoryPathIdentifiers: List<String>,
        localeKey: LocaleKey,
        isProductSearch: Boolean,
        attributesToFilterOut: List<Token<TAXONOMY_ATTRIBUTE>>?,
    ): CategoryAttributeCache.CategoryAttributeSlugData {
        return filterableAttributeCategoryCache.getAttributeSlugData(
            categoryPathIdentifiers = categoryPathIdentifiers.toSet(),
            localeKey = localeKey,
            isProductSearch = isProductSearch,
            attributeTokensToFilterOut = attributesToFilterOut?.toSet(),
        )
    }
}
