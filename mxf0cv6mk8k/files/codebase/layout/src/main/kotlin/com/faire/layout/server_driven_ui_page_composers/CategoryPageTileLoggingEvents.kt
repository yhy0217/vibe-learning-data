package com.faire.layout.server_driven_ui_page_composers

// Category-page impression/batch-view logging event names. Kept local to category page helpers
// rather than OnClickEventNames, which is reserved for on-click analytics naming.
internal object CategoryPageTileLoggingEvents {
    const val PRODUCTS_BATCH_VIEW = "categories-product_batch-view"
    const val BRANDS_BATCH_VIEW = "categories-brand_batch-view"
    const val LEGACY_BRAND_TILE_CLICK = "brands-brand_tile-click"
}
