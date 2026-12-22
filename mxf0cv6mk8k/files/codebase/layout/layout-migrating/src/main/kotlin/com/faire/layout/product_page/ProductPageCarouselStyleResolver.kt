package com.faire.layout.product_page

import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder.Companion.STANDARD_PRODUCT_CAROUSEL_STYLE
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.proto.data.CarouselStyle.FractionalTileWidth
import com.faire.proto.data.CarouselStyle.TileWidth
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing

/**
 * Product-page carousel chrome, reproducing what
 * [com.faire.layout.server_driven_ui_converters.components.SDUICarouselComponentConverter] builds for a
 * `PRODUCT_TILE_CAROUSEL` on `DisplayPage.PRODUCT_PAGE`: the standard product tile widths, with the web
 * `xLargeAndAbove` slot dropped unless [ProductPageCarouselTileParity.showXLargeTile] restores it, and
 * product-page horizontal margins. Shared by the modernized product-page carousel recommenders so they
 * stay flush with each other.
 */
object ProductPageCarouselStyleResolver {
    fun carouselStyle(isMobileApp: Boolean, showXLargeTile: Boolean): SDUICarouselComponentFactory.StyleSpec =
        if (isMobileApp) {
            STANDARD_PRODUCT_CAROUSEL_STYLE
        } else {
            STANDARD_PRODUCT_CAROUSEL_STYLE.copy(tileWidth = webTileWidth(showXLargeTile))
        }

    fun webTileWidth(showXLargeTile: Boolean): TileWidth =
        TileWidth(
            fractional = FractionalTileWidth(
                responsiveTilesPerSlide = if (showXLargeTile) {
                    SDUICarouselComponentFactory.STANDARD_PRODUCT_TILES_PER_SLIDE
                } else {
                    SDUICarouselComponentFactory.STANDARD_PRODUCT_TILES_PER_SLIDE.copy(xLargeAndAbove = null)
                },
            ),
        )

    fun componentContainerStyle(isMobileApp: Boolean): SDUIComponentContainerFactory.ComponentContainerStyleSpec =
        SDUIComponentContainerFactory.ComponentContainerStyleSpec(
            horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
                if (isMobileApp) {
                    ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE)
                } else {
                    ResponsiveSpacing(desktopAndAbove = Spacing.SPACING_NONE, tabletAndAbove = Spacing.R)
                },
            ),
        )
}
