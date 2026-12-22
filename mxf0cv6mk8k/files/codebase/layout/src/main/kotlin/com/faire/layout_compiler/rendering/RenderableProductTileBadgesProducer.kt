package com.faire.layout_compiler.rendering

import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.sections.BadgesSectionMapper
import com.faire.layout.product_tiles.presentation.toProductTileData
import com.faire.layout_compiler.RecommenderFailureIsolator
import com.faire.layout_compiler.RecommenderStep
import com.faire.layout_compiler.product_tiles.producers.DebugBadgesVisibilityResolver
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.layout_compiler.product_tiles.rendering.qualifiers.TruncatedProductTiles
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.badges.BadgeList
import com.faire.proto.tiles.presentation.RenderableProductTileBadgesSection
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RenderableProductTileBadgesProducer @Inject constructor(
    private val debugBadgesVisibilityResolver: DebugBadgesVisibilityResolver,
) : Producer {
    @Produces
    fun produces(
        containers: Map<ContainerKey, ProductTileContainerData>,
        @TruncatedProductTiles tiles: Map<ContainerKey, List<ProductTileData>>,
        badgeLists: Map<ContainerKey, Map<String, BadgeList?>>,
        sessionData: Result<SessionData>,
    ): Map<ContainerKey, Map<String, RenderableProductTileBadgesSection?>> {
        if (badgeLists.isEmpty()) return mapOf()

        val showDebugBadges = shouldShowDebugBadges(sessionData.getOrNull())
        return ContainerSectionRenderer.renderEach(containers, tiles) { containerKey, _ ->
            badgeLists[containerKey]?.mapValues { (_, badgeList) ->
                BadgesSectionMapper.map(badgeList?.toProductTileData(), includeHiddenBadges = showDebugBadges)
            }
        }
    }

    private fun shouldShowDebugBadges(sessionData: SessionData?): Boolean {
        if (sessionData == null) return false

        return RecommenderFailureIsolator.runOrNull(
            recommenderClassName = RenderableProductTileBadgesProducer::class.simpleName,
            step = RecommenderStep.RENDER_PRODUCT_TILES,
            productArea = ProductArea.PRODUCT_TILE,
        ) { debugBadgesVisibilityResolver.shouldShowDebugBadges(sessionData) } == true
    }
}
