package com.faire.layout.homepage

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.CoreLayoutSetting.CONDENSED_RECENTLY_VIEWED_TILE_WEB_XP_260604
import com.faire.layout.CoreLayoutSetting.RESPONSIVE_MOBILE_TILE_WIDTH_260306
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommenderProductTileResolver
import com.faire.layout.recommendations.sdui.testRecommenderProductCarouselBuilder
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.Tile
import com.faire.proto.data.Tile.ProductTileVariant.CONDENSED
import com.faire.proto.data.Tile.ProductTileVariant.DISCOVERY_TILE
import com.faire.proto.data.TileLoggingData
import com.faire.settings.Settings
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class RecentlyViewedProductsSduiRecommenderLayoutV2Test {
    @get:Rule val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val seeMoreLayoutRecommenderUtils = mockk<SeeMoreLayoutRecommenderUtils>()
    private val recentlyViewedRecommendationService = mockk<RecentlyViewedRecommendationService>()
    private val layoutRecommenderUtils = mockk<LayoutRecommenderUtils>()
    private val stringTranslator = mockk<StringTranslator>()
    private val settings = mockk<Settings>()
    private val tileResolver = mockk<RecommenderProductTileResolver>()
    private val productCarouselBuilder = testRecommenderProductCarouselBuilder(tileResolver = tileResolver)
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>(relaxed = true)
    private val requestInformation = mockk<RequestInformation>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val renderableTileAdaptor = mockk<LoggedInRenderableProductTileAdaptor>()
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)

    private val capturedVariants = mutableListOf<Tile.ProductTileVariant>()
    private val capturedTileRendering = mutableListOf<ProductTileRenderingSpec>()

    private val retailerToken: Token<RETAILER> = "r_test".toToken()
    private val context = mockk<LayoutCompilerContext>()
    private val sessionData = mockk<SessionData>()

    private lateinit var recommender: RecentlyViewedProductsSduiRecommenderV2

    @Before
    fun setUp() {
        recommender = RecentlyViewedProductsSduiRecommenderV2(
            layoutRecommenderUtils = layoutRecommenderUtils,
            seeMoreLayoutRecommenderUtils = seeMoreLayoutRecommenderUtils,
            recentlyViewedRecommendationService = recentlyViewedRecommendationService,
            genericProductTokenRecommenderFactory = mockk(relaxed = true),
            retailerPreSignUpProductFetcherFactory = mockk(relaxed = true),
            productCarouselBuilder = productCarouselBuilder,
            sduiNavigationLinkResolver = sduiNavigationLinkResolver,
            renderableTileAdaptorResolver = renderableTileAdaptorResolver,
            urlFactoryBuilderProvider = mockk(relaxed = true),
            stringTranslator = stringTranslator,
            settings = settings,
            actionScopedRequestInformation = actionScopedRequestInformation,
        )

        every { context.retailerToken } returns retailerToken
        every { context.displayPage } returns LayoutElement.DisplayPage.HOMEPAGE
        every { context.sessionData } returns sessionData
        every { context.isMultiUserRetailer } returns false
        every { context.platform } returns LayoutElement.Platform.WEB
        every { context.requestId } returns null
        every { sessionData.retailerToken } returns retailerToken
        every { seeMoreLayoutRecommenderUtils.getMaxTokensForLayout(any()) } returns 20
        every {
            layoutRecommenderUtils.maybeAdjustLayoutElementForSeeMore(any(), any())
        } answers { firstArg() }

        every { actionScopedRequestInformation.getIfInScope() } returns requestInformation
        every { requestInformation.isMobileApp } returns false
        every { stringTranslator.get("layout.recently_viewed.title") } returns "Recently viewed"
        every { settings.get(any<RetailerSessionData>(), CONDENSED_RECENTLY_VIEWED_TILE_WEB_XP_260604) } returns false
        every { settings.get(any<RetailerSessionData>(), RESPONSIVE_MOBILE_TILE_WIDTH_260306) } returns false
        every {
            layoutRecommenderUtils.getSeeMoreCta(any(), any(), any())
        } returns LayoutRecommenderUtils.CtaData(ctaText = null, ctaLink = null)
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929,
            )
        } returns null
        every {
            tileResolver.resolveProductTiles(
                context = any(),
                data = any(),
                batch = any(),
                variant = capture(capturedVariants),
                viewOnTheWeb = any(),
                skipTileOnMissingBrand = any(),
                tileRendering = capture(capturedTileRendering),
            )
        } returns listOf(Tile(loggingData = TileLoggingData(tilePosition = 0)))
    }

    /**
     * Runs [RecentlyViewedProductsSduiRecommenderV2.convert] through the real
     * product-carousel builder (only its [RecommenderProductTileResolver] dependency is
     * stubbed) so the resulting carousel style and on-view actions can be asserted on directly,
     * rather than needing to capture arguments passed to a mocked collaborator.
     */
    private fun convertToComponent(data: RecentlyViewedProductsSduiDataV2): Component =
        recommender.convert(context, data, mockk<TileBatch>()).single()

    private fun baseData(
        tokens: List<String> = listOf("p1", "p2", "p3"),
    ): RecentlyViewedProductsSduiDataV2 = RecentlyViewedProductsSduiDataV2(
        recommenderClassName = "RecentlyViewedProductsSduiRecommenderV2",
        onClickEventName = "recently_visited_products_jump_back_in",
        recoveryKeys = tokens.map { ProductForEnrichment(token = it.toToken()) },
    )

    @Test
    fun `uses fetched tokens, no setting assigned`() {
        val tokens = listOf("p1", "p2", "p3")
        every {
            recentlyViewedRecommendationService.resolveCarousel(
                retailerToken = retailerToken,
                offlineRetrievedProductTokens = tokens,
                maxTokens = 20,
                retailerSessionData = any(),
            )
        } returns RecentlyViewedRecommendationService.Carousel(tokens)

        val updated = recommender.update(context, baseData(tokens))

        assertThat(updated).isNotNull()
        assertThat(updated!!.recoveryKeys.map { it.token }).containsExactlyElementsOf(tokens.map { it.toToken() })
        assertThat(updated.type).isEqualTo(ComponentType.PRODUCT_TILE_CAROUSEL)
        assertThat(updated.settingsToAssignOnClientView).isEmpty()
    }

    @Test
    fun `returns null when fewer than 3 tokens`() {
        every {
            recentlyViewedRecommendationService.resolveCarousel(any(), any(), any(), any())
        } returns null

        val updated = recommender.update(context, baseData(listOf("p1", "p2")))

        assertThat(updated).isNull()
    }

    @Test
    fun `propagates assignSettingOnClientView from the carousel`() {
        val tokens = listOf("p1", "p2", "p3")
        every {
            recentlyViewedRecommendationService.resolveCarousel(any(), any(), any(), any())
        } returns RecentlyViewedRecommendationService.Carousel(
            tokens = tokens,
            assignSettingOnClientView = listOf("SOME_SETTING"),
        )

        val updated = recommender.update(context, baseData(tokens))

        assertThat(updated).isNotNull()
        assertThat(updated!!.settingsToAssignOnClientView).containsExactly("SOME_SETTING")
    }

    @Test
    fun `multi-user retailer - title resolved in convert path`() {
        every { context.isMultiUserRetailer } returns true
        every { stringTranslator.get("layout.recently_viewed.multi_users_retailer_title") } returns "Your team's recently viewed"
        val tokens = listOf("p1", "p2", "p3")
        every {
            recentlyViewedRecommendationService.resolveCarousel(any(), any(), any(), any())
        } returns RecentlyViewedRecommendationService.Carousel(tokens)

        val updated = recommender.update(context, baseData(tokens))

        assertThat(updated).isNotNull()
        assertThat(stringTranslator.get("layout.recently_viewed.multi_users_retailer_title")).isEqualTo("Your team's recently viewed")
    }

    @Test
    fun `convert - web - uses the homepage product carousel style`() {
        stubSeeMoreCta()

        assertHomepageProductCarousel(convertToComponent(baseData()), isMobileApp = false, hasCta = true)
    }

    @Test
    fun `convert - app - uses the homepage product carousel style`() {
        every { requestInformation.isMobileApp } returns true
        every { context.platform } returns LayoutElement.Platform.APP
        stubSeeMoreCta()

        assertHomepageProductCarousel(convertToComponent(baseData()), isMobileApp = true, hasCta = true)
    }

    @Test
    fun `convert - renderable tile gate off - tiles keep the legacy shape`() {
        convertToComponent(baseData())

        assertThat(capturedTileRendering.single().renderableTileAdaptor).isNull()
    }

    @Test
    fun `convert - renderable tile gate on - the adaptor is handed to the tile builder`() {
        enableRenderableTile()

        convertToComponent(baseData())

        assertThat(capturedTileRendering.single().renderableTileAdaptor).isSameAs(renderableTileAdaptor)
    }

    @Test
    fun `convert - renderable tile gate on - web discovery variant reaches the adaptor`() {
        enableRenderableTile()

        convertToComponent(baseData())

        assertThat(capturedVariants.single()).isEqualTo(DISCOVERY_TILE)
    }

    @Test
    fun `convert - renderable tile gate on - condensed variant reaches the adaptor on the app`() {
        enableRenderableTile()
        every { requestInformation.isMobileApp } returns true

        convertToComponent(baseData())

        assertThat(capturedVariants.single()).isEqualTo(CONDENSED)
    }

    @Test
    fun `convert - renderable tile gate on - condensed variant reaches the adaptor behind the web XP`() {
        enableRenderableTile()
        every { settings.get(any<RetailerSessionData>(), CONDENSED_RECENTLY_VIEWED_TILE_WEB_XP_260604) } returns true

        convertToComponent(baseData())

        assertThat(capturedVariants.single()).isEqualTo(CONDENSED)
    }

    @Test
    fun `convert - renderable tile gate leaves the see more CTA and carousel onView untouched`() {
        stubSeeMoreCta()
        val legacyComponent = convertToComponent(baseData())

        enableRenderableTile()
        val renderableComponent = convertToComponent(baseData())

        assertThat(renderableComponent.carouselComponent!!.ctaButton)
            .isEqualTo(legacyComponent.carouselComponent!!.ctaButton)
        assertThat(renderableComponent.onView).isEqualTo(legacyComponent.onView)
        assertThat(renderableComponent.onView.mapNotNull { it.assignSetting?.settingName }).containsExactly(
            RESPONSIVE_MOBILE_TILE_WIDTH_260306.name,
            CONDENSED_RECENTLY_VIEWED_TILE_WEB_XP_260604.name,
        )
    }

    private fun stubSeeMoreCta() {
        every {
            layoutRecommenderUtils.getSeeMoreCta(any(), any(), any())
        } returns LayoutRecommenderUtils.CtaData(ctaText = "Shop all", ctaLink = "/recently-viewed")
        every { sduiNavigationLinkResolver.resolveLink(any()) } returns "/recently-viewed"
    }

    private fun enableRenderableTile() {
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929,
            )
        } returns renderableTileAdaptor
    }
}
