package com.faire.layout.brand_page

import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.proto.data.SearchMakerProductsRequest.ClientSize
import com.faire.search.settings.BrandPageHideCategoryFiltersAfterSearchXpSetting.BRAND_PAGE_HIDE_CATEGORY_FILTERS_AFTER_SEARCH_XP_261203
import com.faire.search.settings.BrandPageHideFiltersForSmallCatalogsXpSetting.BRAND_PAGE_HIDE_FILTERS_FOR_SMALL_CATALOGS_XP_261203
import com.faire.settings.Settings
import com.faire.settings.definitions.ExperimentSetting
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val SMALL_CATALOG_PRODUCT_COUNT_THRESHOLD = 10L
private const val SMALL_CATALOG_MAX_RAIL_CATEGORY_NODES = 1

internal data class BrandPageCategoryRailCollapseDecision(
    val isClosedByDefault: Boolean,
    val settingsToAssignOnView: List<String>,
) {
    companion object {
        val NOT_ELIGIBLE = BrandPageCategoryRailCollapseDecision(
            isClosedByDefault = false,
            settingsToAssignOnView = listOf(),
        )
    }
}

/**
 * Decides whether the desktop brand-page Categories rail starts collapsed, from at most one experiment per request.
 * A desktop search reads [BRAND_PAGE_HIDE_CATEGORY_FILTERS_AFTER_SEARCH_XP_261203]. Otherwise, retailers viewing a
 * small catalog (fewer than ten products, or at most one category node in the rail) on an available rail read
 * [BRAND_PAGE_HIDE_FILTERS_FOR_SMALL_CATALOGS_XP_261203]. The rail starts collapsed for the treatment arm. Buckets are
 * read without recording assignment; the client records it when the rail area is on screen, so prefetched navigation
 * responses do not assign.
 */
@Singleton
internal class BrandPageCategoryRailCollapseResolver @Inject constructor(
    private val settings: Settings,
) {
    fun resolve(
        sessionData: SessionData?,
        clientSize: ClientSize,
        query: String?,
        isCategoryRailAvailable: Boolean,
        catalogProductCount: Long?,
        railCategoryNodeCount: Int,
    ): BrandPageCategoryRailCollapseDecision {
        val retailer = RetailerSessionData.fromSessionData(sessionData)
            ?: return BrandPageCategoryRailCollapseDecision.NOT_ELIGIBLE
        if (clientSize == ClientSize.DESKTOP && !query.isNullOrBlank()) {
            return assignOnView(retailer, BRAND_PAGE_HIDE_CATEGORY_FILTERS_AFTER_SEARCH_XP_261203)
        }
        if (!isCategoryRailAvailable) return BrandPageCategoryRailCollapseDecision.NOT_ELIGIBLE
        if (!isSmallCatalog(catalogProductCount, railCategoryNodeCount)) {
            return BrandPageCategoryRailCollapseDecision.NOT_ELIGIBLE
        }
        return assignOnView(retailer, BRAND_PAGE_HIDE_FILTERS_FOR_SMALL_CATALOGS_XP_261203)
    }

    private fun assignOnView(
        retailer: RetailerSessionData,
        setting: ExperimentSetting<Boolean, RetailerSessionData>,
    ): BrandPageCategoryRailCollapseDecision {
        return BrandPageCategoryRailCollapseDecision(
            isClosedByDefault = settings.get(retailer, setting),
            settingsToAssignOnView = listOf(setting.name),
        )
    }

    private fun isSmallCatalog(catalogProductCount: Long?, railCategoryNodeCount: Int): Boolean {
        val hasFewProducts = catalogProductCount != null && catalogProductCount < SMALL_CATALOG_PRODUCT_COUNT_THRESHOLD
        return hasFewProducts || railCategoryNodeCount <= SMALL_CATALOG_MAX_RAIL_CATEGORY_NODES
    }
}
