package com.faire.layout_compiler.rendering

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProducer
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductTileBrandData
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.layout_compiler.product_tiles.rendering.ProductTileBadgeCandidatesProducer
import com.faire.layout_compiler.product_tiles.rendering.ProductTileBadgeListsProducer
import com.faire.layout_compiler.product_tiles.rendering.qualifiers.TruncatedProductTiles
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.Produces
import com.faire.proto.data.RetrievalAndRankingDebugInfoPerProduct

@ProducerGraph
@TagProductArea(ProductArea.PRODUCT_TILE)
@LayoutRenderingExecutor
@Dependency(ProductTileBadgeCandidatesProducer::class)
@Dependency(ProductTileBadgeListsProducer::class)
@Dependency(ProductTileLoggingDataProducer::class)
@Dependency(RenderableProductTileActionsProducer::class)
@Dependency(RenderableProductTileAdDisclaimerProducer::class)
@Dependency(RenderableProductTileBadgesProducer::class)
@Dependency(RenderableProductTileBrandInfoProducer::class)
@Dependency(RenderableProductTileCandidatesProducer::class, TruncatedProductTiles::class)
@Dependency(RenderableProductTileLayoutProducer::class)
@Dependency(RenderableProductTileMediaProducer::class)
@Dependency(RenderableProductTileMetadataProducer::class)
@Dependency(RenderableProductTilesProducer::class)
@Dependency(SessionDataProducer::class)
internal interface RenderableProductTileGraph : Producer {
    @Produces
    fun produce(
        containers: Map<ContainerKey, ProductTileContainerData>,
        brandsByToken: Map<Token<BRAND>, ProductTileBrandData>,
        retrievalAndRankingDebugInfo: Map<ContainerKey, Map<String, RetrievalAndRankingDebugInfoPerProduct>>,
    ): Map<ContainerKey, List<RenderedProductTile>>
}
