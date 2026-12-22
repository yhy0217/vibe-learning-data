package com.faire.layout.product_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.TextStyleType
import com.faire.settings.Settings
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS)
internal class ProductPageGridSubtitleStyleResolverTest {
    @get:Rule val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val settings = mockk<Settings>()
    private val resolver = ProductPageGridSubtitleStyleResolver(settings)

    @Test
    fun `Slate carousel arm on web uses the label style with the default color`() {
        givenSlateCarousel(true)

        assertThat(resolver.resolve(compilerContext(LayoutElement.Platform.WEB)))
            .isEqualTo(ProductPageGridSubtitleStyleResolver.Style(type = TextStyleType.LABEL, color = null))
    }

    @Test
    fun `Slate carousel arm on the app uses the label style with the subdued color`() {
        givenSlateCarousel(true)

        assertThat(resolver.resolve(compilerContext(LayoutElement.Platform.APP))).isEqualTo(
            ProductPageGridSubtitleStyleResolver.Style(
                type = TextStyleType.LABEL,
                color = ColorTokenKey.CORE_TEXT_SECONDARY,
            ),
        )
    }

    @Test
    fun `legacy carousel arm uses the paragraph style`() {
        givenSlateCarousel(false)

        assertThat(resolver.resolve(compilerContext(LayoutElement.Platform.APP)))
            .isEqualTo(ProductPageGridSubtitleStyleResolver.Style(type = TextStyleType.PARAGRAPH, color = null))
    }

    @Test
    fun `signed-out sessions use the paragraph style without reading the setting`() {
        val signedOut = mockk<SessionData>(relaxed = true) {
            every { retailerToken } returns null
        }

        assertThat(resolver.resolve(compilerContext(LayoutElement.Platform.WEB, signedOut)))
            .isEqualTo(ProductPageGridSubtitleStyleResolver.Style(type = TextStyleType.PARAGRAPH, color = null))
        verify(exactly = 0) { settings.get(any<RetailerSessionData>(), SDUI_SLATE_CAROUSEL_261006) }
    }

    private fun givenSlateCarousel(enabled: Boolean) {
        every { settings.get(any<RetailerSessionData>(), SDUI_SLATE_CAROUSEL_261006) } returns enabled
    }

    private fun compilerContext(
        platform: LayoutElement.Platform,
        session: SessionData = mockk<RetailerSessionData>(relaxed = true),
    ): UnimplementedLayoutCompilerContext {
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
        }.apply {
            setPlatform(platform)
        }
    }
}
