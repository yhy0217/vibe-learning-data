package com.faire.layout_compiler

import com.faire.brand.reviews.BrandReviewSummaryFetcher
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.proto.data.BrandTile
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.QuickAddProductTile
import com.faire.proto.layout.LayoutBrand

data class EnrichedProductTile(
    val productTile: ProductTileData,
    val brand: LeanProductTile.Brand?,
    // Only used in monolith. Not expected to be used in Layout, and should be deprecated after service extraction to Layout completes.
    val quickAddProductTile: QuickAddProductTile?,
)

data class EnrichedBrandTile(
    val brandTile: BrandTile,
    val layoutBrand: LayoutBrand?,
    val reviewSummary: BrandReviewSummaryFetcher.BrandReviewSummary?,
)
