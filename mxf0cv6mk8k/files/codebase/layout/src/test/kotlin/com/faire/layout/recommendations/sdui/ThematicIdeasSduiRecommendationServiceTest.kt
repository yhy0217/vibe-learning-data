package com.faire.layout.recommendations.sdui

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.THEMATIC_IDEA
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.time.Clock
import com.faire.layout.ProductForEnrichment
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.testSDUITextSiblingDualWriter
import com.faire.layout.server_driven_ui_converters.utils.testSlateCarouselEligibilityResolver
import com.faire.layout.thematic_ideas.LayoutThematicIdeasFetcher
import com.faire.layout_compiler.BatchContext
import com.faire.proto.data.Action
import com.faire.proto.data.Component
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.ResponsiveFloat
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.proto.data.Tile
import com.faire.proto.data.TileLoggingData
import com.faire.retailers.thematic_ideas.ThematicIdeaData
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

private const val TITLE = "Ideas for you"
private const val COMPONENT_NAME = "test_thematic_ideas_carousel"
private const val PEEK_TOLERANCE = 0.001f
private val NOW = Instant.parse("2026-10-26T12:00:00Z")

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class ThematicIdeasSduiRecommendationServiceTest {
    private val layoutThematicIdeasFetcher = mockk<LayoutThematicIdeasFetcher>()
    private val tileResolver = mockk<RecommenderThematicIdeaTileResolver>()
    private val settings = mockk<Settings>()
    private val retailerSession = mockk<RetailerSessionData>(relaxed = true)
    private val clock = mockk<Clock>()

    private val service = ThematicIdeasSduiRecommendationService(
        layoutThematicIdeasFetcher = layoutThematicIdeasFetcher,
        tileResolver = tileResolver,
        slateEligibilityResolver = testSlateCarouselEligibilityResolver(settings),
        clock = clock,
        sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
    )

    private val retailerToken = Token.generate<RETAILER>()

    init {
        every { clock.currentInstant() } returns NOW
        stubSlateCarouselSetting(enabled = false)
    }

    @Test
    fun `getThematicIdeas filters excludedIdeas and sorts by rank`() {
        val excluded = idea(rank = 1)
        val lowerRank = idea(rank = 3)
        val higherRank = idea(rank = 2)
        every { layoutThematicIdeasFetcher.getThematicIdeasForRetailer(retailerToken) } returns
            listOf(excluded, lowerRank, higherRank)

        val result = service.getThematicIdeas(retailerToken, excludedIdeas = setOf(excluded.token))

        assertThat(result).containsExactly(higherRank, lowerRank)
    }

    @Test
    fun `getThematicIdeas keeps ideas that were never shown or shown within 24 hours`() {
        val neverShown = idea(rank = 1)
        val shownRecently = idea(rank = 2).copy(firstShownAt = NOW.minus(Duration.ofHours(23)))
        val shownExactly24HoursAgo = idea(rank = 3).copy(firstShownAt = NOW.minus(Duration.ofHours(24)))
        every { layoutThematicIdeasFetcher.getThematicIdeasForRetailer(retailerToken) } returns
            listOf(neverShown, shownRecently, shownExactly24HoursAgo)

        assertThat(service.getThematicIdeas(retailerToken))
            .containsExactly(neverShown, shownRecently, shownExactly24HoursAgo)
    }

    @Test
    fun `getThematicIdeas drops ideas first shown more than 24 hours ago`() {
        val fresh = idea(rank = 1)
        val expired = idea(rank = 2).copy(firstShownAt = NOW.minus(Duration.ofHours(24)).minusSeconds(1))
        every { layoutThematicIdeasFetcher.getThematicIdeasForRetailer(retailerToken) } returns listOf(fresh, expired)

        assertThat(service.getThematicIdeas(retailerToken)).containsExactly(fresh)
    }

    @Test
    fun `markShown stamps the ideas with the current time`() {
        val ideas = listOf(idea(rank = 1))
        every { layoutThematicIdeasFetcher.markShown(ideas, NOW) } returns Unit

        service.markShown(ideas)

        verify { layoutThematicIdeasFetcher.markShown(ideas, NOW) }
    }

    @Test
    fun `getThematicIdeas defaults to excluding nothing`() {
        val ideaA = idea(rank = 1)
        val ideaB = idea(rank = 2)
        every { layoutThematicIdeasFetcher.getThematicIdeasForRetailer(retailerToken) } returns listOf(ideaB, ideaA)

        assertThat(service.getThematicIdeas(retailerToken)).containsExactly(ideaA, ideaB)
    }

    @Test
    fun `buildThematicIdeasCarousel returns empty when no ideas are given`() {
        val result = service.buildThematicIdeasCarousel(
            context = context(),
            ideas = listOf(),
            productKeys = listOf(),
            batch = mockk<BatchContext>(),
            title = TITLE,
            componentName = COMPONENT_NAME,
            componentContainerData = null,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `buildThematicIdeasCarousel returns empty when the tile resolver produces no tiles`() {
        val idea = idea(rank = 1)
        val batch = mockk<BatchContext>()
        val productKeys = listOf(ProductForEnrichment(token = idea.productTokens.single().id.toToken()))
        every { tileResolver.resolveThematicIdeaTiles(listOf(idea), productKeys, batch) } returns listOf()

        val result = service.buildThematicIdeasCarousel(
            context = context(),
            ideas = listOf(idea),
            productKeys = productKeys,
            batch = batch,
            title = TITLE,
            componentName = COMPONENT_NAME,
            componentContainerData = null,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `buildThematicIdeasCarousel wraps the resolved tiles in a carousel Component`() {
        val idea = idea(rank = 1)
        val batch = mockk<BatchContext>()
        val productKeys = listOf(ProductForEnrichment(token = idea.productTokens.single().id.toToken()))
        val tile = Tile(
            loggingData = TileLoggingData(instanceIdentifier = idea.token.id, tilePosition = 1),
            onClick = listOf(Action(navigate = NavigateAction(link = "/ideas/${idea.token.id}"))),
        )
        every { tileResolver.resolveThematicIdeaTiles(listOf(idea), productKeys, batch) } returns listOf(tile)

        val component = service.buildThematicIdeasCarousel(
            context = context(),
            ideas = listOf(idea),
            productKeys = productKeys,
            batch = batch,
            title = TITLE,
            componentName = COMPONENT_NAME,
            componentContainerData = null,
        ).single()

        assertThat(component.loggingData?.componentName).isEqualTo(COMPONENT_NAME)
        assertThat(component.carouselComponent?.title?.text).isEqualTo(TITLE)
        assertThat(component.carouselComponent?.tiles).containsExactly(tile)
    }

    @Test
    fun `buildThematicIdeasCarousel applies the given componentContainerStyle`() {
        val idea = idea(rank = 1)
        val batch = mockk<BatchContext>()
        val productKeys = listOf(ProductForEnrichment(token = idea.productTokens.single().id.toToken()))
        every { tileResolver.resolveThematicIdeaTiles(listOf(idea), productKeys, batch) } returns listOf(Tile())

        val component = service.buildThematicIdeasCarousel(
            context = context(),
            ideas = listOf(idea),
            productKeys = productKeys,
            batch = batch,
            title = TITLE,
            componentName = COMPONENT_NAME,
            componentContainerData = null,
            componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
                    responsiveHorizontalSpacing = ResponsiveSpacing(tabletAndAbove = Spacing.XXL),
                ),
            ),
        ).single()

        assertThat(component.style?.responsiveHorizontalSpacing)
            .isEqualTo(ResponsiveSpacing(tabletAndAbove = Spacing.XXL))
    }

    @Test
    fun `buildThematicIdeasCarousel uses responsive tile spacing`() {
        val component = buildSingleTileCarousel()

        assertThat(component.carouselComponent?.style?.tileSpacing).isNull()
        assertThat(component.carouselComponent?.style?.responsiveTileSpacing)
            .isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.XS, tabletAndAbove = Spacing.S))
    }

    @Test
    fun `buildThematicIdeasCarousel declares fractional tiles per slide`() {
        val idea = idea(rank = 1)
        val batch = mockk<BatchContext>()
        val productKeys = listOf(ProductForEnrichment(token = idea.productTokens.single().id.toToken()))
        every { tileResolver.resolveThematicIdeaTiles(listOf(idea), productKeys, batch) } returns listOf(Tile())

        val component = service.buildThematicIdeasCarousel(
            context = context(),
            ideas = listOf(idea),
            productKeys = productKeys,
            batch = batch,
            title = TITLE,
            componentName = COMPONENT_NAME,
            componentContainerData = null,
        ).single()

        assertThat(component.carouselComponent?.style?.tileWidth?.fractional?.responsiveTilesPerSlide)
            .isEqualTo(ResponsiveFloat(mobileAndAbove = 1.1f, tabletAndAbove = 2.1f, desktopAndAbove = 3f))
    }

    @Test
    fun `buildThematicIdeasCarousel stays gen-1 and assigns the setting on view when the setting is off`() {
        val component = buildSingleTileCarousel(onView = listOf(Action(navigate = NavigateAction(link = "/seen"))))

        with(component.carouselComponent!!) {
            assertThat(title?.text).isEqualTo(TITLE)
            assertThat(style).isNotNull()
            assertThat(header_).isNull()
            assertThat(itemsPerView).isNull()
            assertThat(peekNextPercent).isNull()
        }
        assertThat(component.onView.first().navigate?.link).isEqualTo("/seen")
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(SDUI_SLATE_CAROUSEL_261006.name)
    }

    @Test
    fun `buildThematicIdeasCarousel emits a Slate carousel with peek when the setting is on`() {
        stubSlateCarouselSetting(enabled = true)

        val component = buildSingleTileCarousel(onView = listOf(Action(navigate = NavigateAction(link = "/seen"))))

        with(component.carouselComponent!!) {
            assertThat(header_?.title).isEqualTo(TITLE)
            assertThat(header_?.description).isNull()
            assertThat(itemsPerView).isEqualTo(ResponsiveInt(mobileAndAbove = 1, tabletAndAbove = 2, desktopAndAbove = 3))
            assertThat(peekNextPercent!!).isCloseTo(0.1f, within(PEEK_TOLERANCE))
            assertThat(action).isNull()
            assertThat(title).isNull()
            assertThat(style).isNull()
            assertThat(ctaButton).isNull()
        }
        assertThat(component.loggingData?.componentName).isEqualTo(COMPONENT_NAME)
        assertThat(component.onView.first().navigate?.link).isEqualTo("/seen")
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(SDUI_SLATE_CAROUSEL_261006.name)
    }

    @Test
    fun `buildThematicIdeasCarousel stays gen-1 and does not assign on view for a non-retailer session`() {
        stubSlateCarouselSetting(enabled = true)
        val nonRetailerSession = mockk<SessionData>(relaxed = true) {
            every { this@mockk.retailerToken } returns null
        }

        val component = buildSingleTileCarousel(sessionData = nonRetailerSession)

        assertThat(component.carouselComponent?.itemsPerView).isNull()
        assertThat(component.carouselComponent?.title?.text).isEqualTo(TITLE)
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName }).isEmpty()
    }

    private fun buildSingleTileCarousel(
        sessionData: SessionData = retailerSession,
        onView: List<Action> = listOf(),
    ): Component {
        val idea = idea(rank = 1)
        val batch = mockk<BatchContext>()
        val productKeys = listOf(ProductForEnrichment(token = idea.productTokens.single().id.toToken()))
        every { tileResolver.resolveThematicIdeaTiles(listOf(idea), productKeys, batch) } returns listOf(Tile())

        return service.buildThematicIdeasCarousel(
            context = context(sessionData),
            ideas = listOf(idea),
            productKeys = productKeys,
            batch = batch,
            title = TITLE,
            componentName = COMPONENT_NAME,
            componentContainerData = null,
            onView = onView,
        ).single()
    }

    private fun stubSlateCarouselSetting(enabled: Boolean) {
        every { settings.get(retailerSession, SDUI_SLATE_CAROUSEL_261006) } returns enabled
    }

    private fun idea(rank: Int): ThematicIdeaData = ThematicIdeaData(
        token = Token.generate<THEMATIC_IDEA>(),
        retailerToken = retailerToken,
        name = "Cozy Autumn Picks",
        description = "Warm up your shelves",
        productTokens = listOf(Token.generate<PRODUCT>()),
        rank = rank,
    )

    private fun context(sessionData: SessionData = retailerSession): UnimplementedLayoutCompilerContext {
        val compilerSessionData = sessionData
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = compilerSessionData
        }.apply { setRequestId("test-request") }
    }
}
