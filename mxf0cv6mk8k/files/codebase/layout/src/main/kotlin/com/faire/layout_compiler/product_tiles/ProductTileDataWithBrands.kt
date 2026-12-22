package com.faire.layout_compiler.product_tiles

import com.faire.layout.LeanProductTilesWithBrands
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.toLeanProductTile
import com.faire.proto.data.LeanProductTile
import com.faire.scope.LegacyRenderingConfig

data class ProductTileDataWithBrands(
    val products: Map<LegacyRenderingConfig, List<ProductTileData>>,
    val brands: Map<String, LeanProductTile.Brand>,
) {
    fun toLeanProductTilesWithBrands(): LeanProductTilesWithBrands {
        return LeanProductTilesWithBrands(
            products = products.mapValues { (_, tiles) -> tiles.map { it.toLeanProductTile() } },
            brands = brands,
        )
    }
}
