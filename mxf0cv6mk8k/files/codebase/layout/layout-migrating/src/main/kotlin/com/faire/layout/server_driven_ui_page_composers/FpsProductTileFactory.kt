package com.faire.layout.server_driven_ui_page_composers

import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptor
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIProductTileFactory
import com.faire.proto.data.Action
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Tile

/**
 * Builds one FPS grid tile-wrapper [Component] via [SDUIProductTileFactory.buildTile], passing a
 * feed-absolute [tilePosition] rather than the batch-restarting index [SDUIProductTileFactory.buildTiles]
 * uses, and always forcing the [Tile.SduiProductTile] representation rather than falling back to
 * [com.faire.proto.data.ProductWithBrandInfoTile] on web.
 *
 * Callers own any per-tile enrichment (e.g. the carousel experiment) ahead of time; [leanProductTile]
 * is built as-is.
 */
@TagProductArea(ProductArea.SDUI)
object FpsProductTileFactory {
    fun buildComponent(
        leanProductTile: LeanProductTile,
        tilePosition: Int,
        isMobileApp: Boolean,
        variant: Tile.ProductTileVariant,
        responsiveVariant: Tile.ResponsiveProductTileVariant?,
        brand: LeanProductTile.Brand?,
        urlFactory: UrlFactory,
        navigationResolver: SDUINavigationLinkResolver,
        requestId: String?,
        componentName: String,
        componentContainerDefinition: ComponentContainerDefinition?,
        onView: List<Action> = listOf(),
        style: Component.ComponentStyle? = null,
        renderableTileAdaptor: RenderableProductTileAdaptor?,
    ): Component? {
        val tile = SDUIProductTileFactory.buildTile(
            leanProductTile = leanProductTile,
            tilePosition = tilePosition,
            isMobileApp = isMobileApp,
            variant = variant,
            responsiveVariant = responsiveVariant,
            brandSource = brand?.let { SDUIProductTileFactory.TileBrandSource.SingleBrand(brand = it) },
            urlFactory = urlFactory,
            navigationResolver = navigationResolver,
            tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = renderableTileAdaptor),
            forceSduiProductTile = true,
        ) ?: return null

        return FpsTileWrapperComponentFactory.buildOne(
            spec = FpsTileWrapperComponentFactory.FpsTileWrapperSpec(
                tile = tile,
                componentName = componentName,
                componentContainerDefinition = componentContainerDefinition,
                onView = onView,
                style = style,
            ),
            requestId = requestId,
        )
    }
}
