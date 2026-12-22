package com.faire.layout.homepage

import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentFactory.TileSpacingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory.HorizontalSpacing
import com.faire.proto.data.Component
import com.faire.proto.data.FaireIcon
import org.assertj.core.api.Assertions.assertThat

/**
 * Every homepage product carousel test calls this, so a carousel that stops using
 * [HomepageProductCarouselStyle] fails its own tests.
 */
internal fun assertHomepageProductCarousel(component: Component, isMobileApp: Boolean, hasCta: Boolean) {
    val expectedStyle = HomepageProductCarouselStyle.CAROUSEL_STYLE
    val expectedContainer = HomepageProductCarouselStyle.containerStyle(isMobileApp).horizontalSpacing
    val carousel = component.carouselComponent!!

    with(carousel.style!!) {
        assertThat(tileWidth).isEqualTo(expectedStyle.tileWidth)
        assertThat(responsiveTileSpacing)
            .isEqualTo((expectedStyle.tileSpacing as TileSpacingSpec.Responsive).responsiveSpacing)
        assertThat(navigationControl).isEqualTo(expectedStyle.navigationControl)
        assertThat(loopBehavior).isEqualTo(expectedStyle.loopBehavior)
    }
    assertThat(component.style!!.responsiveHorizontalSpacing)
        .isEqualTo((expectedContainer as HorizontalSpacing.ResponsiveSpacing).responsiveHorizontalSpacing)

    if (!hasCta) {
        assertThat(carousel.ctaButton).isNull()
        return
    }
    val ctaButton = carousel.ctaButton!!
    if (isMobileApp) {
        assertThat(ctaButton.iconAndText?.icon?.type).isEqualTo(FaireIcon.Type.ARROW)
        assertThat(carousel.tiles.mapNotNull { it.buttonTile }).isEmpty()
    } else {
        assertThat(ctaButton.text).isNotBlank()
    }
}
