package com.faire.layout.recommendations.sdui

import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUIBrandTileFactory
import com.faire.layout_compiler.BatchContext
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderDataWithBrandTiles
import com.faire.proto.data.Tile
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Shared "recover → order → build SDUI tiles" step for modernized brand recommenders, used by
 * [RecommenderBrandCarouselBuilder]. Mirrors [RecommenderProductTileResolver] for
 * [RecommenderDataWithBrandTiles].
 */
@Singleton
class RecommenderBrandTileResolver @Inject internal constructor(
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val navigationResolver: SDUINavigationLinkResolver,
) {
    /**
     * Recovers [data]'s effective recovery keys and builds the SDUI [Tile]s in recovery-key order
     * (the ranked order the recommendation service produced), or an empty list if nothing recovers.
     */
    fun resolveBrandTiles(
        context: LayoutCompilerContext,
        data: RecommenderDataWithBrandTiles,
        batch: BatchContext,
        variant: Tile.SduiBrandTileVariant = Tile.SduiBrandTileVariant.DEFAULT_BRAND_TILE,
        viewOnTheWeb: Boolean = true,
    ): List<Tile> {
        val effectiveKeys = data.effectiveBrandTokens(context)
        val tilesByToken = batch.recoverBrandTiles(effectiveKeys)
        val orderedBrandTiles = effectiveKeys.mapNotNull { token -> tilesByToken[token]?.brandTile }
        if (orderedBrandTiles.isEmpty()) return listOf()

        val isMobileApp = requestInformationProvider.getIfInScope()?.isMobileApp == true

        return SDUIBrandTileFactory.buildBrandTiles(
            brandTiles = orderedBrandTiles,
            isMobileApp = isMobileApp,
            urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = viewOnTheWeb),
            navigationResolver = navigationResolver,
            brandTileVariant = variant,
            requestId = context.requestId,
        )
    }
}
