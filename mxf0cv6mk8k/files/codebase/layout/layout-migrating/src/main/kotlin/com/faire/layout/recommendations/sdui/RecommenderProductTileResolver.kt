package com.faire.layout.recommendations.sdui

import com.faire.common.TokenType
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.layout.products.FindSimilarTilePostProcessor
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIProductTileFactory
import com.faire.layout.withRootImpressionId
import com.faire.layout_compiler.BatchContext
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderDataWithProducts
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Tile
import com.faire.proto.data.Tile.ProductTileVariant
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Shared "recover → order → build SDUI tiles" step for modernized product recommenders, used by
 * [RecommenderProductCarouselBuilder] and [RecommenderProductGridBuilder] so both surface identical
 * tiles from the same data. Holds the request-scoped providers so callers don't thread them through.
 */
@Singleton
class RecommenderProductTileResolver @Inject internal constructor(
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val navigationResolver: SDUINavigationLinkResolver,
    private val imageCarouselEnricher: RecommenderProductTileImageCarouselEnricher,
    private val findSimilarTilePostProcessor: FindSimilarTilePostProcessor,
) {
    /**
     * Recovers [data]'s effective recovery keys and builds the SDUI [Tile]s in recovery-key order
     * (the ranked order the recommendation service produced), or an empty list if nothing recovers.
     *
     * Reads the *effective* recovery keys off the context: the framework moves `productCandidateId`-
     * bearing keys there via `AdjustedRecommenderDataProducer`, so they may not be on `data.recoveryKeys`.
     *
     * Set [applyImageCarousel] to put the grid in the product-tile image-carousel experiment; see
     * [RecommenderProductTileImageCarouselEnricher] for why it is applied to the tile data.
     * [findSimilarRootImpressionId] is backfilled onto the tile data for the same reason: a built
     * [Tile] may hold a renderable tile, which carries no `findSimilarProductsMetadata` to patch.
     */
    fun resolveProductTiles(
        context: LayoutCompilerContext,
        data: RecommenderDataWithProducts,
        batch: BatchContext,
        variant: ProductTileVariant = ProductTileVariant.DISCOVERY_TILE,
        viewOnTheWeb: Boolean = true,
        skipTileOnMissingBrand: Boolean = false,
        tileRendering: ProductTileRenderingSpec,
        containerStyle: LeanProductTile.ContainerStyle? = null,
        applyImageCarousel: Boolean = false,
        allowImageCarouselHint: Boolean = true,
        findSimilarRootImpressionId: String? = null,
        primaryNavigationContext: SDUIProductTileFactory.PdpReferenceContext? = null,
    ): List<Tile> {
        val orderedTiles = data.recoverOrderedProductTiles(context, batch)
        if (orderedTiles.isEmpty()) return listOf()

        val brandMap = orderedTiles
            .mapNotNull { enriched ->
                val brand = enriched.brand ?: return@mapNotNull null
                val brandToken = brand.token?.toToken<TokenType.BRAND>() ?: return@mapNotNull null
                brandToken to brand
            }
            .toMap()
        val brandSource = SDUIProductTileFactory.TileBrandSource.MultipleBrands(brandMap = brandMap)

        val isMobileApp = requestInformationProvider.getIfInScope()?.isMobileApp == true

        val productTiles = orderedTiles
            .map(EnrichedProductTile::productTile)
            .let { tiles ->
                if (containerStyle == null) {
                    tiles
                } else {
                    tiles.map { it.copy(containerStyle = containerStyle) }
                }
            }
            .map { it.withRootImpressionId(findSimilarRootImpressionId) }

        val imageCarousel = if (applyImageCarousel) {
            imageCarouselEnricher.resolve(
                productTiles = productTiles,
                isMobileApp = isMobileApp,
                allowHint = allowImageCarouselHint,
            )
        } else {
            null
        }

        val tiles = findSimilarTilePostProcessor.buildTilesWithVisualOverwhelmHide(
            tileRendering = tileRendering,
            hasFindSimilar = productTiles.any { it.findSimilarProductsMetadata != null },
        ) { resolvedTileRendering ->
            SDUIProductTileFactory.buildTiles(
                productTiles = imageCarousel?.applyToProductTiles(productTiles) ?: productTiles,
                isMobileApp = isMobileApp,
                variant = variant,
                brandSource = brandSource,
                urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = viewOnTheWeb),
                navigationResolver = navigationResolver,
                skipTileOnMissingBrand = skipTileOnMissingBrand,
                primaryNavigationContext = primaryNavigationContext,
                tileRendering = resolvedTileRendering,
            )
        }
        return imageCarousel?.applyOnViewActions(tiles) ?: tiles
    }
}
