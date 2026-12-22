package com.faire.seo

import com.faire.search.filters.SearchFilterKeys.NAVIGATION_PATH_PREFIX
import com.faire.search.options.MakerValueOption

/**
 * Builds the ordered list of search filter keys used to look up category / suppliers metadata.
 *
 * Mirrors `PageDataService.buildFilterKeys` in the monolith. Extracted as a pure object so the
 * key construction can be tested without spinning up the rest of `SeoMetadataService`.
 */
internal object SeoFilterKeyBuilder {
    fun buildFilterKeys(
        navigationPath: String,
        brandValue: String?,
        productTypeFilterKey: String? = null,
    ): List<String> {
        val filterKeys = mutableListOf("$NAVIGATION_PATH_PREFIX$navigationPath")
        if (brandValue != null) {
            filterKeys.add("${MakerValueOption.OPTION_KEY_PREFIX}${brandValue.replace("-", "_")}")
        }
        if (productTypeFilterKey != null) {
            filterKeys.add(productTypeFilterKey)
        }
        return filterKeys
    }
}
