package com.faire.layout.brand_page.shared.brand_page_navigation.service

private const val TAB_SEPARATOR = "|"

/**
 * Resolves which single brand-page navigation node should be marked `isSelected`, from the request's `categoryKey`
 * and `query`. Pure logic; `BrandPageNavigationFetcher` applies the result to the node tree.
 */
internal object BrandPageNavigationSelector {
    const val DEFAULT_SELECTED_KEY = "category:All Products"
    const val PREVIOUSLY_ORDERED_NODE_KEY = "previously_ordered"
    const val COLLECTIONS_NODE_KEY = "collections"
    const val ABOUT_NODE_KEY = "about"

    fun resolveSelectedKey(
        categoryKey: String?,
        query: String?,
        availableKeys: Set<String>,
        tabKeys: Set<String>,
    ): String? {
        val resolvedKey = when {
            categoryKey.isNullOrBlank() -> DEFAULT_SELECTED_KEY
            !query.isNullOrBlank() -> DEFAULT_SELECTED_KEY
            else -> categoryKey
        }
        val owningTabKey = tabKeys.firstOrNull { resolvedKey.startsWith("$it$TAB_SEPARATOR") }
        return when {
            resolvedKey in availableKeys -> resolvedKey
            owningTabKey != null -> owningTabKey
            DEFAULT_SELECTED_KEY in availableKeys -> DEFAULT_SELECTED_KEY
            else -> null
        }
    }
}
