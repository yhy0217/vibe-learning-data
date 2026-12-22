package com.faire.layout.brand_page

import com.faire.search.filters.SearchFilterKeys

private const val MAX_SORT_KEY_BYTES = 1024

/**
 * Maps a brand-catnav node to the sort key used in the `brand_catnav_node_image` dataset.
 *
 * The SK is the node's identifier component — its filter key (the node `key`) minus the category prefix that
 * search composes catnav filter keys with. The prefixes are sourced from [SearchFilterKeys] (the shared
 * core-search-filters-api module that search composes the keys from) so this decode stays in sync with search.
 */
internal object BrandCatnavNodeImageKeys {
    // Reserved sort key for the per-brand fallback image set (up to 8 images), used when a node has no row.
    const val BRAND_DEFAULT_SK = "__brand_default__"

    private const val CATEGORY_PREFIX = SearchFilterKeys.CATEGORY_KEY_PREFIX
    private const val PREORDER_PREFIX = SearchFilterKeys.CATEGORY_KEY_PREFIX + SearchFilterKeys.PREORDER_KEY_PREFIX

    fun isStorableSk(sk: String): Boolean = sk.toByteArray(Charsets.UTF_8).size <= MAX_SORT_KEY_BYTES

    fun skForFilterKey(filterKey: String): String = when {
        filterKey.startsWith(PREORDER_PREFIX) -> filterKey.removePrefix(PREORDER_PREFIX)
        filterKey.startsWith(CATEGORY_PREFIX) -> filterKey.removePrefix(CATEGORY_PREFIX)
        else -> filterKey
    }
}
