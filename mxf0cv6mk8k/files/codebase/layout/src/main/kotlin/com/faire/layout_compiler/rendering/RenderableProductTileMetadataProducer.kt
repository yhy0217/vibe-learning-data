package com.faire.layout_compiler.rendering

import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.sections.BrandInfoSectionMapper
import com.faire.layout.product_tiles.presentation.sections.MetadataSectionMapper
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.layout_compiler.product_tiles.rendering.qualifiers.TruncatedProductTiles
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.RetrievalAndRankingDebugInfoPerProduct
import com.faire.proto.tiles.presentation.RenderableProductTileBrandInfoSection
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RenderableProductTileMetadataProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        containers: Map<ContainerKey, ProductTileContainerData>,
        @TruncatedProductTiles tiles: Map<ContainerKey, List<ProductTileData>>,
        brandInfoSections: Map<ContainerKey, Map<String, RenderableProductTileBrandInfoSection?>>,
        retrievalAndRankingDebugInfo: Map<ContainerKey, Map<String, RetrievalAndRankingDebugInfoPerProduct>>,
    ): Map<ContainerKey, Map<String, RenderableProductTileMetadata>> {
        return ContainerSectionRenderer.renderEach(containers, tiles) { containerKey, containerTiles ->
            val brandInfo = brandInfoSections[containerKey] ?: return@renderEach null
            val debugInfoByImpressionId = retrievalAndRankingDebugInfo[containerKey].orEmpty()
            ContainerSectionRenderer.associateByImpressionId(containerTiles) { impressionId, tile ->
                MetadataSectionMapper.mapRendered(
                    productTile = tile,
                    showsTags = false,
                    showsStandardBrandInfo = BrandInfoSectionMapper.showsStandardBrandInfo(
                        brandInfo.getValue(impressionId),
                    ),
                    retrievalAndRankingDebugInfo = debugInfoByImpressionId[impressionId],
                )
            }
        }
    }
}
