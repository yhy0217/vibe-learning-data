package com.faire.layout.pages.cart

import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder.Companion.STANDARD_PRODUCT_CAROUSEL_STYLE
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.proto.data.CarouselStyle.FractionalTileWidth
import com.faire.proto.data.CarouselStyle.TileWidth
import com.faire.proto.data.ResponsiveFloat
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing

internal object CartListWebCarouselStyle {
    val PRODUCT_CAROUSEL: SDUICarouselComponentFactory.StyleSpec =
        STANDARD_PRODUCT_CAROUSEL_STYLE.copy(
            tileWidth = TileWidth(
                fractional = FractionalTileWidth(
                    responsiveTilesPerSlide = ResponsiveFloat(
                        mobileAndAbove = 2f,
                        tabletAndAbove = 3f,
                        desktopAndAbove = 5f,
                        xLargeAndAbove = null,
                    ),
                ),
            ),
        )

    val CONTAINER: SDUIComponentContainerFactory.ComponentContainerStyleSpec =
        SDUIComponentContainerFactory.ComponentContainerStyleSpec(
            horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
                ResponsiveSpacing(
                    tabletAndAbove = Spacing.SPACING_NONE,
                    desktopAndAbove = Spacing.SPACING_NONE,
                ),
            ),
        )
}
