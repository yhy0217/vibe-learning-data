package com.faire.layout_compiler.product_tiles.producers

import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.toProductTileData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.LeanProductTile
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@RunOnRequestThread
internal class LayoutRpcProductTileDataProducer @Inject constructor() : Producer {
    @Produces
    fun produce(
        leanProductTilesByRenderingConfig: Map<LegacyRenderingConfig, List<LeanProductTile>>,
    ): Map<LegacyRenderingConfig, List<ProductTileData>> {
        return leanProductTilesByRenderingConfig.mapValues { (_, tiles) -> tiles.map { it.toProductTileData() } }
    }
}
