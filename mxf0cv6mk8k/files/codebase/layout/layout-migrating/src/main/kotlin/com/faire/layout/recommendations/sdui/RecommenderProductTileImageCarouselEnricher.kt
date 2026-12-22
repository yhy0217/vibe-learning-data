package com.faire.layout.recommendations.sdui

import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.server_driven_ui_page_composers.ProductTileImageCarouselExperimentData
import com.faire.layout.server_driven_ui_page_composers.ProductTileImageCarouselExperimentFactory
import com.faire.proto.data.Tile
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Resolves the product-tile image-carousel experiment for a recommender grid so
 * [RecommenderProductTileResolver] can enrich its [ProductTileData]s before they are built.
 *
 * The carousel must be applied to the tile data rather than to the finished [Tile]: a renderable tile's media
 * section is derived from the `imageCarousel` on the tile data the factory adapts, so a config written onto an
 * already-built tile never reaches it and the tile renders a single image. Search and the home feed enrich the
 * tile data for the same reason.
 *
 * Returns null for sessions without a retailer and for grids where no tile has a second image to swipe to,
 * neither of which is in the experiment. Recommender grids render a single page, so the hint is always
 * evaluated against page 1. Surfaces that enable the carousel without the swipe hint clear `allowHint`.
 */
@Singleton
internal class RecommenderProductTileImageCarouselEnricher @Inject constructor(
    private val settings: Settings,
    private val sessionDataProvider: SessionDataProvider,
    private val experimentFactory: ProductTileImageCarouselExperimentFactory,
) {
    fun resolve(
        productTiles: List<ProductTileData>,
        isMobileApp: Boolean,
        allowHint: Boolean = true,
    ): RecommenderProductTileImageCarousel? {
        if (productTiles.none { it.images.size > 1 }) return null
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get()) ?: return null

        val experiment = experimentFactory.createFromProductTileData(
            settings = settings,
            retailerSessionData = retailerSessionData,
            productTiles = productTiles,
            isFirstPage = true,
            hintSeenCount = experimentFactory.getHintSeenCount(
                retailerToken = retailerSessionData.retailerToken,
                isMobileApp = isMobileApp,
            ),
            allowHint = allowHint,
        )
        return RecommenderProductTileImageCarousel(
            experiment = experiment,
            assignedProductToken = productTiles.getOrNull(experiment.firstCarouselTileIndex)?.product?.token,
            isMobileApp = isMobileApp,
        )
    }
}

/** The resolved experiment for one grid: its per-tile carousel config and where its assignment belongs. */
internal data class RecommenderProductTileImageCarousel(
    private val experiment: ProductTileImageCarouselExperimentData,
    private val assignedProductToken: String?,
    private val isMobileApp: Boolean,
) {
    fun applyToProductTiles(productTiles: List<ProductTileData>): List<ProductTileData> =
        productTiles.mapIndexed { index, productTile ->
            experiment.applyToTile(productTile = productTile, tileIndex = index)
        }

    /**
     * Puts the experiment's assignment on the tile built from the first tile data that could show a carousel,
     * found by product token rather than by index because building drops tiles with missing data, which would
     * otherwise shift the assignment onto a neighbouring tile. Applying twice is a no-op.
     */
    fun applyOnViewActions(tiles: List<Tile>): List<Tile> {
        if (assignedProductToken == null) return tiles
        val onViewActions = experiment.firstCarouselTileOnViewActions(isMobileApp = isMobileApp)

        return tiles.map { tile ->
            if (tile.loggingData?.instanceIdentifier == assignedProductToken) {
                tile.copy(onView = tile.onView + onViewActions.filterNot { it in tile.onView })
            } else {
                tile
            }
        }
    }
}
