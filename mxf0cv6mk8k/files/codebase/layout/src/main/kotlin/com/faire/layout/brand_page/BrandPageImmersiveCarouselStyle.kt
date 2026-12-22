package com.faire.layout.brand_page

import com.faire.layout.recommendations.sdui.RecommenderBrandCarouselBuilder
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentFactory
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.CarouselStyle.FractionalTileWidth
import com.faire.proto.data.CarouselStyle.TileWidth

/**
 * Carousel style for the immersive brand tile, on web and the apps: one tile and a peek of the next on mobile, three
 * and a peek on tablet, and 5 tiles per slide on desktop / XL desktop at the bottom of the grid or 4 in the
 * infinite-scroll feed, since the immersive tile is taller. The apps size the tile from this width, so it is never
 * content-sized. Slate items per view and peek are derived from this style, and feed styling keeps these counts rather
 * than adding an extra tile.
 */
internal object BrandPageImmersiveCarouselStyle {
    private const val MOBILE_TILES_PER_SLIDE = 1.3f
    private const val TABLET_TILES_PER_SLIDE = 3.3f
    private const val BOTTOM_DESKTOP_TILES_PER_SLIDE = 5f
    private const val FEED_DESKTOP_TILES_PER_SLIDE = 4f

    val STYLE: SDUICarouselComponentFactory.StyleSpec =
        buildStyle(desktopTilesPerSlide = BOTTOM_DESKTOP_TILES_PER_SLIDE)
    val FEED_STYLE: SDUICarouselComponentFactory.StyleSpec =
        buildStyle(desktopTilesPerSlide = FEED_DESKTOP_TILES_PER_SLIDE)

    fun styleFor(context: LayoutCompilerContext): SDUICarouselComponentFactory.StyleSpec =
        if (context.layoutCompiler is BrandPageFeedLayoutCompiler) FEED_STYLE else STYLE

    private fun buildStyle(desktopTilesPerSlide: Float): SDUICarouselComponentFactory.StyleSpec {
        val standard = RecommenderBrandCarouselBuilder.STANDARD_BRAND_CAROUSEL_STYLE
        val tilesPerSlide = checkNotNull(standard.tileWidth?.fractional?.responsiveTilesPerSlide)
        return standard.copy(
            tileWidth = TileWidth(
                fractional = FractionalTileWidth(
                    responsiveTilesPerSlide = tilesPerSlide.copy(
                        mobileAndAbove = MOBILE_TILES_PER_SLIDE,
                        tabletAndAbove = TABLET_TILES_PER_SLIDE,
                        desktopAndAbove = desktopTilesPerSlide,
                        xLargeAndAbove = desktopTilesPerSlide,
                    ),
                ),
            ),
        )
    }
}
