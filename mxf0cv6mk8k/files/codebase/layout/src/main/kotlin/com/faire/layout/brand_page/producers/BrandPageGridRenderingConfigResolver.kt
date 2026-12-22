package com.faire.layout.brand_page.producers

import com.faire.layout.brand_page.isNewArrivalsTabKey
import com.faire.scope.LegacyRenderingConfig
import com.faire.search.filters.SearchFilterKeys

internal object BrandPageGridRenderingConfigResolver {
    fun resolveRenderingConfig(filterKeys: List<String>): LegacyRenderingConfig = resolve(
        filterKeys = filterKeys,
        newArrivals = LegacyRenderingConfig.EVALUATE_NEW_ARRIVALS_FOCUS,
        bestsellers = LegacyRenderingConfig.EVALUATE_BESTSELLERS_FOCUS,
        default = LegacyRenderingConfig.EVALUATE,
    )

    fun resolveFeedGridRenderingConfig(filterKeys: List<String>): LegacyRenderingConfig = resolve(
        filterKeys = filterKeys,
        newArrivals = LegacyRenderingConfig.BRAND_PAGE_GRID_NEW_ARRIVALS_FOCUS,
        bestsellers = LegacyRenderingConfig.BRAND_PAGE_GRID_BESTSELLERS_FOCUS,
        default = LegacyRenderingConfig.BRAND_PAGE_GRID,
    )

    private fun resolve(
        filterKeys: List<String>,
        newArrivals: LegacyRenderingConfig,
        bestsellers: LegacyRenderingConfig,
        default: LegacyRenderingConfig,
    ): LegacyRenderingConfig {
        val keys = filterKeys.toSet()
        return when {
            keys.any { it.isNewArrivalsTabKey() } -> newArrivals
            SearchFilterKeys.BESTSELLERS_KEY in keys -> bestsellers
            else -> default
        }
    }
}
