package com.faire.layout_compiler.rendering

import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.sections.LayoutSectionMapper
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.tiles.presentation.RenderableProductTileLayout
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RenderableProductTileLayoutProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        containers: Map<ContainerKey, ProductTileContainerData>,
    ): Map<ContainerKey, RenderableProductTileLayout> {
        return ContainerSectionRenderer.renderEach(containers) { _, container ->
            LayoutSectionMapper.map(container.configuration.productTilePolicy.layout.contentLayout)
        }
    }
}
