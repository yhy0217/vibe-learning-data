package com.faire.layout_compiler.product_tiles.adapters

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.product_tiles.ProductTileDataWithBrands
import com.faire.layout_compiler.product_tiles.producers.VisibleProductTileData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.LeanProductTile
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@RunOnRequestThread
internal class LayoutProductTileDataWithBrandsProducer @Inject constructor(
    private val productTilesFilteredOutMonitor: ProductTilesFilteredOutMonitor,
) : Producer {
    @Produces
    fun produce(
        originalProductTokens: List<Token<PRODUCT>>,
        visibleProductTileData: VisibleProductTileData,
        leanProductTileBrands: Map<Token<BRAND>, LeanProductTile.Brand>,
        displayPage: ComponentDisplayPage,
    ): ProductTileDataWithBrands {
        val productTileDataByRenderingConfig = visibleProductTileData.byRenderingConfig
        // A product can appear in more than one LegacyRenderingConfig (e.g. both a "bestsellers" and a
        // "new arrivals" carousel), so counting distinct tokens across scopes avoids double-counting
        // the same product and going negative here.
        productTilesFilteredOutMonitor.record(
            originalCount = originalProductTokens.distinct().size,
            filteredCount = productTileDataByRenderingConfig.values.flatten().mapToSet { it.product?.token }.size,
            displayPage = displayPage,
            source = ProductTilesFilteredOutSource.LEAN_PRODUCT_TILES,
        )

        return ProductTileDataWithBrands(
            products = productTileDataByRenderingConfig,
            brands = leanProductTileBrands.mapKeys { it.key.id },
        )
    }
}
