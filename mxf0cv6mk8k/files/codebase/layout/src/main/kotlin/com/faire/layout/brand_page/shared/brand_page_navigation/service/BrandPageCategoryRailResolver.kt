package com.faire.layout.brand_page.shared.brand_page_navigation.service

import com.faire.layout.services.NavigationSection
import com.faire.layout.services.NavigationSection.SectionType
import com.faire.proto.data.SearchMakerProductsRequest.ClientSize

private const val TAB_SEPARATOR = "|"
private const val PREORDER_TAB_KEY = "category:Preorder"

/**
 * Decides whether desktop web shows the Categories rail beside the brand-page grid. The rail narrows the open tab, so
 * it renders only on All Products, on Preorder, on the tab search scoped its categories to, and on a category picked
 * from the rail itself. Every other Featured tab is a fixed result set the rail cannot narrow, and Collections, About,
 * and Previously Ordered are not product grids.
 */
internal object BrandPageCategoryRailResolver {
    private val TABS_WITH_CATEGORY_RAIL = setOf(BrandPageNavigationSelector.DEFAULT_SELECTED_KEY, PREORDER_TAB_KEY)
    private val NON_GRID_KEYS = setOf(
        BrandPageNavigationSelector.COLLECTIONS_NODE_KEY,
        BrandPageNavigationSelector.ABOUT_NODE_KEY,
        BrandPageNavigationSelector.PREVIOUSLY_ORDERED_NODE_KEY,
    )

    /**
     * [categoryKey] is the raw request key, not [BrandPageNavigationSelector.resolveSelectedKey]'s result: a search
     * on a Featured tab keeps that tab's key here, so the rail stays hidden. Without a [query], it shows on the tab
     * [scopedTabKey] names, since search keeps query results brand-wide.
     */
    fun isAvailable(
        clientSize: ClientSize,
        categoryKey: String?,
        query: String?,
        scopedTabKey: String?,
        sections: List<NavigationSection>,
    ): Boolean {
        val railScopedTabKey = scopedTabKey.takeIf { query.isNullOrBlank() }
        if (clientSize != ClientSize.DESKTOP) return false
        if (sections.none { it.sectionType != SectionType.FEATURED && it.nodes.isNotEmpty() }) return false
        if (categoryKey.isNullOrBlank()) return true
        if (categoryKey in NON_GRID_KEYS) return false
        return sections
            .asSequence()
            .filter { it.sectionType == SectionType.FEATURED }
            .flatMap { it.nodes }
            .mapNotNull { it.key }
            .filterNot { it in TABS_WITH_CATEGORY_RAIL || it == railScopedTabKey }
            .none { categoryKey == it || categoryKey.startsWith("$it$TAB_SEPARATOR") }
    }
}
