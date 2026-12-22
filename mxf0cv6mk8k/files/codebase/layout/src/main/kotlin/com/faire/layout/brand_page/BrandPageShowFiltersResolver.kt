package com.faire.layout.brand_page

import com.faire.category.CategoryNames
import com.faire.search.filters.SearchFilterKeys
import com.faire.search.filters.SearchFilterKeys.CATEGORY_KEY_PREFIX

internal object BrandPageShowFiltersResolver {
    private val FEATURED_SPECIAL_CATEGORY_KEYS = setOf(
        SearchFilterKeys.BESTSELLERS_KEY,
        "$CATEGORY_KEY_PREFIX${CategoryNames.MAKER_CUSTOMIZABLE}",
        "$CATEGORY_KEY_PREFIX${CategoryNames.SALE}",
    )

    private fun isFeaturedSpecialCategoryKey(key: String): Boolean =
        key in FEATURED_SPECIAL_CATEGORY_KEYS || key.isNewArrivalsTabKey()

    fun shouldShowFilters(
        filterKeys: List<String>,
        totalResults: Long,
        isNavUxTreatment: Boolean,
    ): Boolean {
        if (!isNavUxTreatment && filterKeys.any { isFeaturedSpecialCategoryKey(it) }) {
            return false
        }
        return totalResults > 0L || filterKeys.isNotEmpty()
    }

    fun hasUserVisibleFilters(filterKeys: List<String>): Boolean =
        filterKeys.any { !isFeaturedSpecialCategoryKey(it) }
}
