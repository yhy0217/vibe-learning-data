package com.faire.layout_compiler.rendering

import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.sections.AdDisclaimerSectionMapper
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.layout_compiler.product_tiles.rendering.qualifiers.TruncatedProductTiles
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.tiles.presentation.RenderableProductTileAdDisclaimer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RenderableProductTileAdDisclaimerProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        containers: Map<ContainerKey, ProductTileContainerData>,
        @TruncatedProductTiles tiles: Map<ContainerKey, List<ProductTileData>>,
    ): Map<ContainerKey, Map<String, RenderableProductTileAdDisclaimer?>> {
        return ContainerSectionRenderer.renderEach(containers, tiles) { _, containerTiles ->
            ContainerSectionRenderer.associateByImpressionId(containerTiles) { _, tile ->
                tile.product?.let { AdDisclaimerSectionMapper.map(it) }
            }
        }
    }
}
