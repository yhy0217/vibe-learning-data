package com.faire.layout.homepage

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.FaireIcon
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val CTA_LABEL = "See all"
private const val CTA_LINK = "/cta"

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class HomepageProductCarouselStyleTest {
    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `cta button is an arrow on the app and the label on web`(isMobileApp: Boolean) {
        val button = HomepageProductCarouselStyle.Cta(label = CTA_LABEL, link = CTA_LINK).button(isMobileApp)!!

        with(button.button!!) {
            assertThat(variant).isEqualTo(ButtonUIElement.ButtonVariant.TERTIARY)
            assertThat(label).isEqualTo(if (isMobileApp) "" else CTA_LABEL)
            assertThat(icon?.type).isEqualTo(if (isMobileApp) FaireIcon.Type.ARROW else null)
            assertThat(contentDescription).isEqualTo("CAROUSEL_CTA_BUTTON")
        }
        assertThat(button.onClick.single().navigate!!.link).isEqualTo(CTA_LINK)
    }
}
