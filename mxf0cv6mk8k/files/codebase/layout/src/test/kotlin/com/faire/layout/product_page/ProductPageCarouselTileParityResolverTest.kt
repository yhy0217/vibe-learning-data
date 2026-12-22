package com.faire.layout.product_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.pdp.ProductPageSetting.PDP_CAROUSEL_TILE_PARITY_XP_261022
import com.faire.proto.data.LayoutElement
import com.faire.settings.Settings
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageCarouselTileParityResolverTest {
    @get:Rule val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val settings = mockk<Settings>()
    private val resolver = ProductPageCarouselTileParityResolver(settings)

    @Test
    fun `web retailer in treatment shows the xLarge tile`() {
        givenTreatment(true)

        assertThat(resolver.showXLargeTile(compilerContext())).isTrue()
    }

    @Test
    fun `web retailer in control keeps five tiles`() {
        givenTreatment(false)

        assertThat(resolver.showXLargeTile(compilerContext())).isFalse()
    }

    @Test
    fun `mobile app is not enrolled`() {
        givenTreatment(true)

        assertThat(resolver.showXLargeTile(compilerContext(platform = LayoutElement.Platform.APP))).isFalse()
        verify(exactly = 0) { settings.get(any<RetailerSessionData>(), PDP_CAROUSEL_TILE_PARITY_XP_261022) }
    }

    @Test
    fun `logged out session is not enrolled`() {
        givenTreatment(true)
        val loggedOutSession = retailerSession()
        every { loggedOutSession.isLoggedOut } returns true

        assertThat(resolver.showXLargeTile(compilerContext(session = loggedOutSession))).isFalse()
        verify(exactly = 0) { settings.get(any<RetailerSessionData>(), PDP_CAROUSEL_TILE_PARITY_XP_261022) }
    }

    private fun givenTreatment(enabled: Boolean) {
        every { settings.get(any<RetailerSessionData>(), PDP_CAROUSEL_TILE_PARITY_XP_261022) } returns enabled
    }

    private fun compilerContext(
        platform: LayoutElement.Platform = LayoutElement.Platform.WEB,
        session: SessionData = retailerSession(),
    ): UnimplementedLayoutCompilerContext {
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
        }.apply {
            setPlatform(platform)
        }
    }

    private fun retailerSession(): RetailerSessionData {
        val session = mockk<RetailerSessionData>(relaxed = true)
        every { session.isLoggedOut } returns false
        return session
    }
}
