package com.faire.layout.discover_page

import com.faire.core.env.Env
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.layout.LayoutServiceSetting.ENABLE_LOGGED_OUT_DISCOVER_SDUI_261208
import com.faire.layout.OnClickEventNames
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.proto.data.DiscoverPageLayoutRequest
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ServerColor
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val QUERY = "test-query"
private const val CUSTOM_IMAGE_URL = "https://example.com/custom-image.png"
private const val CUSTOM_ALT_TEXT = "Custom alt text"

@TagProductArea(ProductArea.SEO)
internal class DiscoverPageHeroBannerRecommenderSduiTest {
    private val env = FakeEnv()
    private val settings = mockk<Settings> {
        every { get(ENABLE_LOGGED_OUT_DISCOVER_SDUI_261208) } returns true
    }
    private val imageResolver = mockk<DiscoverPageHeroImageResolver>()
    private val policy = DiscoverPageHeroPolicy(env, settings)
    private val recommender = DiscoverPageHeroBannerRecommender(policy, imageResolver)
    private val nativeRecommender = DiscoverPageHeroSduiRecommender(policy, imageResolver)

    @Test
    fun `production keeps the legacy recommender even with the setting enabled`() {
        val context = context()
        val legacyHero = defaultHero()
        every { imageResolver.resolveCustomContent(QUERY, any(), any()) } returns null

        env.of(Env.PRODUCTION) {
            assertThat(nativeRecommender.produces(context)).isNull()
            assertThat(recommender.updateOrRemoveElement(context, legacyHero)).isSameAs(legacyHero)
        }
    }

    @Test
    fun `signed-in and app requests cannot select the native hero`() {
        assertThat(nativeRecommender.produces(context(loggedOut = false))).isNull()
        assertThat(nativeRecommender.produces(context(requestPlatform = LayoutElement.Platform.APP))).isNull()
    }

    @Test
    fun `missing query removes the hero before SDUI conversion`() {
        val hero = recommender.updateOrRemoveElement(context(query = null), defaultHero())

        assertThat(hero).isNull()
    }

    @Test
    fun `logged-out QA request returns default palette when no custom image matches`() {
        every { imageResolver.resolveCustomContent(QUERY, any(), any()) } returns null
        val context = context()
        val data = nativeRecommender.produces(context) as DiscoverPageHeroSduiData
        val component = nativeRecommender.convert(context, data, TileBatch.EMPTY).single()

        assertThat(component.bannerComponent).isNull()
        with(component.discoverHeroComponent!!) {
            assertThat(backgroundColor).isEqualTo(ServerColor(colorHexValue = "#083114"))
            assertThat(mainTextColor).isEqualTo(ServerColor(colorHexValue = "#ffffff"))
        }
    }

    @Test
    fun `native producer owns the eligible GET hero when the setting is enabled`() {
        every { imageResolver.resolveCustomContent(QUERY, any(), any()) } returns DiscoverPageHeroContent(
            image = Image(url = CUSTOM_IMAGE_URL, altText = CUSTOM_ALT_TEXT),
            backgroundColor = "#e3e",
            mainTextColor = "#000",
        )
        val context = context()

        env.of(Env.DEVELOPMENT) {
            assertThat(recommender.updateOrRemoveElement(context, defaultHero())).isNull()
            val data = nativeRecommender.produces(context) as DiscoverPageHeroSduiData
            assertThat(data.placement).isEqualTo(LayoutElement.Placement.ABOVE_TITLE)
            val component = nativeRecommender.convert(context, data, TileBatch.EMPTY).single()
            assertThat(component.id).isNotBlank()
            with(component.discoverHeroComponent!!) {
                assertThat(image).isEqualTo(Image(url = CUSTOM_IMAGE_URL, altText = CUSTOM_ALT_TEXT))
                assertThat(backgroundColor).isEqualTo(ServerColor(colorHexValue = "#e3e"))
                assertThat(mainTextColor).isEqualTo(ServerColor(colorHexValue = "#000"))
            }
            assertThat(component.loggingData?.componentName).isEqualTo(OnClickEventNames.DISCOVER_PAGE_HERO_BANNER)
        }
    }

    @Test
    fun `native producer does not serve the shared legacy POST graph or a GET without a query`() {
        env.of(Env.DEVELOPMENT) {
            assertThat(nativeRecommender.produces(context(legacy = true))).isNull()
            assertThat(nativeRecommender.produces(context(query = null))).isNull()
        }
    }

    private fun context(
        loggedOut: Boolean = true,
        query: String? = QUERY,
        legacy: Boolean = false,
        requestPlatform: LayoutElement.Platform = LayoutElement.Platform.WEB,
    ): LayoutCompilerContext {
        val session = mockk<SessionData> {
            every { isLoggedOut } returns loggedOut
        }
        return mockk<LayoutCompilerContext>(relaxed = true) {
            every { request } returns DiscoverPageLayoutRequest(query = query)
            every { sessionData } returns session
            every { platform } returns requestPlatform
            every { layoutCompiler } returns null
            every { convertToLegacyLayoutElementComponents } returns legacy
        }
    }

    private fun defaultHero(): LayoutElement = recommender.recommend(mockk()).single()
}
