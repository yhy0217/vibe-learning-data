package com.faire.layout.product_page

import com.faire.proto.data.ButtonElement
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.FaireIcon
import org.assertj.core.api.Assertions.assertThat

internal object MiniShopCarouselCtaAssertions {
    fun assertMobileArrowCtaWithoutTrailingTile(
        carousel: CarouselComponent,
        expectedLink: String,
        expectedProductCount: Int,
    ) {
        with(carousel.ctaButton!!) {
            assertThat(variant).isEqualTo(ButtonElement.ButtonVariant.TERTIARY)
            assertThat(icon?.type).isEqualTo(FaireIcon.Type.ARROW)
            assertThat(text).isNull()
            assertThat(iconAndText).isNull()
            assertThat(contentDescription).isEqualTo("CAROUSEL_CTA_BUTTON")
            assertThat(onClick.single().navigate!!.link).isEqualTo(expectedLink)
        }
        assertThat(carousel.tiles).hasSize(expectedProductCount)
        assertThat(carousel.tiles.mapNotNull { it.buttonTile }).isEmpty()
    }
}
