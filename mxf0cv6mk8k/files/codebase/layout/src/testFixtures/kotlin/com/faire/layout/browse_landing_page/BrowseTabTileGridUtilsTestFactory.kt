package com.faire.layout.browse_landing_page

import com.faire.layout_compiler.layout_enrichment.VisualNavCategoryTileResolver

/**
 * [BrowseTabTileGridUtils]'s constructor is internal to enforce DI-only construction in
 * production code; this exposes real-instance construction for Layout unit tests that want to
 * exercise its actual tile-building logic rather than mocking it.
 */
object BrowseTabTileGridUtilsTestFactory {
    fun create(
        visualNavCategoryTileResolver: VisualNavCategoryTileResolver,
    ): BrowseTabTileGridUtils = BrowseTabTileGridUtils(visualNavCategoryTileResolver = visualNavCategoryTileResolver)
}
