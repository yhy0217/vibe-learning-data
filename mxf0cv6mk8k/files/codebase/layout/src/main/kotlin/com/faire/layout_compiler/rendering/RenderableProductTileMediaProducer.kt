package com.faire.layout_compiler.rendering

import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.sections.MediaSectionMapper
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.layout_compiler.product_tiles.rendering.qualifiers.TruncatedProductTiles
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ResponsiveBoolean
import com.faire.proto.tiles.presentation.RenderableProductTileMediaSection
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RenderableProductTileMediaProducer @Inject constructor(
    private val stringTranslator: StringTranslator,
) : Producer {
    @Produces
    fun produces(
        containers: Map<ContainerKey, ProductTileContainerData>,
        @TruncatedProductTiles tiles: Map<ContainerKey, List<ProductTileData>>,
    ): Map<ContainerKey, Map<String, RenderableProductTileMediaSection?>> {
        return ContainerSectionRenderer.renderEach(containers, tiles) { containerKey, containerTiles ->
            val policy = containers.getValue(containerKey).configuration.productTilePolicy
            val swatchVisibility = ResponsiveBoolean(mobileAndAbove = policy.sections.showMediaSwatches)
            ContainerSectionRenderer.associateByImpressionId(containerTiles) { _, tile ->
                MediaSectionMapper.map(
                    productTile = tile,
                    imageAltText = policy.media.imageAltText,
                    stringTranslator = stringTranslator,
                    swatchVisibility = swatchVisibility,
                    policyAspectRatio = policy.media.aspectRatio,
                )
            }
        }
    }
}
