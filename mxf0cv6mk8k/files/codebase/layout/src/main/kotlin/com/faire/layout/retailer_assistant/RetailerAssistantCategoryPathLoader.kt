package com.faire.layout.retailer_assistant

import com.faire.category.TaxonomyTypeCategoryNameFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RetailerAssistantCategoryPathLoader @Inject constructor(
    private val taxonomyTypeCategoryNameFetcher: TaxonomyTypeCategoryNameFetcher,
) {
    fun load(taxonomyTypeTokens: Set<String>): Map<String, String> {
        if (taxonomyTypeTokens.isEmpty()) {
            return mapOf()
        }

        return taxonomyTypeCategoryNameFetcher.getCategoryPathIdentifiers(taxonomyTypeTokens)
            .mapNotNull { (taxonomyTypeToken, pathIdentifiers) ->
                RetailerAssistantCategoryPathSelector.select(pathIdentifiers)?.let { taxonomyTypeToken to it }
            }
            .toMap()
    }
}
