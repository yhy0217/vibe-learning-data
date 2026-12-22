package com.faire.layout_compiler.product_tiles.enrichment

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.product_tiles.presentation.EnrichedProductTiles
import com.faire.layout.product_tiles.presentation.ProductTileBrandData
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@RunOnRequestThread
internal class EnrichedProductTilesProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        productTilesByToken: Map<Token<PRODUCT>, ProductTileData>,
        productTileBrandsByToken: Map<Token<BRAND>, ProductTileBrandData>,
    ): EnrichedProductTiles {
        return EnrichedProductTiles(
            productTilesByToken = productTilesByToken,
            brandsByToken = productTileBrandsByToken,
        )
    }
}
