package com.faire.layout.homepage.relevance_recommenders.jump_back_in_recommenders

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.BrandForEnrichment
import com.faire.layout.CoreLayoutSetting.RESPONSIVE_MOBILE_TILE_WIDTH_260306
import com.faire.layout.OnClickEventNames
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.recommendations.FromYourMarketListRecommendationService
import com.faire.layout.recommendations.sdui.RecommenderBrandCarouselBuilderTestFactory
import com.faire.layout.recommendations.sdui.RecommenderBrandTileResolver
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.SlateDesignTokenConverter
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.EnrichedBrandTile
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.promotional_events.PromotionalEventsService
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.BrandTile
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.LayoutElement
import com.faire.proto.layout.LayoutRetailer
import com.faire.retailers.pre_signup_activities.RetailerPreSignUpActivity
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class FromYourMarketListSduiRecommenderV2Test {
    private val fromYourMarketListRecommendationService = mockk<FromYourMarketListRecommendationService>()
    private val layoutElementTranslator = mockk<LayoutElementTranslator>()
    private val slateDesignTokenConverter = mockk<SlateDesignTokenConverter>(relaxed = true)
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val settings = mockk<Settings>()
    private val promotionalEventsService = mockk<PromotionalEventsService>(relaxed = true)

    init {
        every { requestInformationProvider.getIfInScope() } returns null
        every { settings.get(any<RetailerSessionData>(), RESPONSIVE_MOBILE_TILE_WIDTH_260306) } returns false
        every { layoutElementTranslator.get("layout.market_homepage_from_your_market_list.main") } returns
            "Brands on My Market List"
        every { layoutElementTranslator.get("layout.market_homepage_from_your_market_list.cta") } returns
            "View My Market List"
        every { layoutElementTranslator.get("layout.market_homepage_from_your_market_list.multi_users_retailer_main") } returns
            "Team market list"
    }

    private val recommender = FromYourMarketListSduiRecommenderV2(
        fromYourMarketListRecommendationService = fromYourMarketListRecommendationService,
        promotionalEventsService = promotionalEventsService,
        brandCarouselBuilder = RecommenderBrandCarouselBuilderTestFactory.create(
            tileResolver = RecommenderBrandTileResolver(
                requestInformationProvider = requestInformationProvider,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = sduiNavigationLinkResolver,
            ),
        ),
        layoutElementTranslator = layoutElementTranslator,
        slateDesignTokenConverter = slateDesignTokenConverter,
        actionScopedRequestInformation = requestInformationProvider,
        sduiNavigationLinkResolver = sduiNavigationLinkResolver,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        settings = settings,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val brandTokens = List(5) { Token.generate<BRAND>() }

    @Test
    fun `generate returns null when service returns null`() {
        val context = calculatorContext()
        every { fromYourMarketListRecommendationService.resolveCarousel(context, retailerToken) } returns null

        assertThat(recommender.generate(context, retailerToken.id)).isNull()
    }

    @Test
    fun `generate returns updated data populated from the shared service`() {
        val context = calculatorContext()
        val carousel = serviceCarousel()
        every { fromYourMarketListRecommendationService.resolveCarousel(context, retailerToken) } returns carousel

        val data = recommender.generate(context, retailerToken.id)!!.single()
        assertThat(data.onClickEventName).isEqualTo(OnClickEventNames.FROM_YOUR_MARKET_LIST)
        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(brandTokens)
    }

    @Test
    fun `update marks multi-user retailers`() {
        val context = compilerContext(session = retailerSession(), isMultiUserRetailer = true)

        val data = recommender.update(context, sampleData())!!

        assertThat(data.isMultiUserRetailer).isTrue()
    }

    @Test
    fun `update resolves the market prefix icon from the currently-featured promotional event`() {
        val context = compilerContext(session = retailerSession(), isMultiUserRetailer = false)
        every { promotionalEventsService.getFeaturedPromotionalEvent(any()) } returns mockk(relaxed = true) {
            every { promotionalEvent } returns mockk(relaxed = true) {
                every { style } returns mockk(relaxed = true) {
                    every { componentTitlePrefixIconType } returns FaireIcon.Type.ARROW
                }
            }
        }

        // sampleData() carries a null icon baked at offline generation; update must override it with the
        // serve-time value (before the fix the offline value was kept, going stale on event changes).
        val data = recommender.update(context, sampleData())!!

        assertThat(data.marketPrefixIconType).isEqualTo(FaireIcon.Type.ARROW)
    }

    @Test
    fun `convert returns empty when no tiles can be recovered from the batch`() {
        val components = recommender.convert(compilerContext(session = retailerSession()), sampleData(), TileBatch.EMPTY)

        assertThat(components).isEmpty()
    }

    @Test
    fun `convert wraps recovered tiles in a brand carousel with the supplied title`() {
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.brandPage(any<String>()) } returns HttpUrl.Builder().scheme("https").host("faire.com").build()

        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverBrandTiles(brandTokens) } returns brandTokens.associateWith { token ->
            EnrichedBrandTile(
                brandTile = BrandTile(token = token.id),
                layoutBrand = null,
                reviewSummary = null,
            )
        }

        val component = recommender.convert(compilerContext(session = retailerSession()), sampleData(), batch).single()

        assertThat(component.carouselComponent).isNotNull()
        assertThat(component.carouselComponent!!.title?.text)
            .isEqualTo("Brands on My Market List")
        assertThat(component.loggingData?.componentName).isEqualTo(OnClickEventNames.FROM_YOUR_MARKET_LIST)
    }

    private fun serviceCarousel(): FromYourMarketListRecommendationService.Carousel =
        FromYourMarketListRecommendationService.Carousel(
            brandTokens = brandTokens,
            promotionalEventType = PromotionalEventType.FAIRE_MARKET_JULY_2025,
            marketListLayoutElementColors = null,
            marketPrefixIconType = null,
            loggingData = ComponentLoggingData(),
        )

    private fun sampleData(): FromYourMarketListUpdatedData = FromYourMarketListUpdatedData(
        recommenderClassName = "FromYourMarketListSduiRecommenderV2",
        onClickEventName = OnClickEventNames.FROM_YOUR_MARKET_LIST,
        identifier = retailerToken.id,
        type = ComponentType.SMALL_MAKER_TILE_CAROUSEL,
        recoveryKeys = brandTokens.map { BrandForEnrichment(token = it) },
        promotionalEventType = PromotionalEventType.FAIRE_MARKET_JULY_2025,
        marketListLayoutElementColors = null,
        marketPrefixIconType = null,
        loggingData = ComponentLoggingData(),
    )

    private fun retailerSession(): RetailerSessionData {
        val session = mockk<RetailerSessionData>(relaxed = true)
        every { session.retailerToken } returns retailerToken
        return session
    }

    private fun calculatorContext(): LayoutCalculatorContext = SduiTestLayoutCalculatorContext(
        retailerToken = retailerToken,
        displayPage = LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2,
    )

    private fun compilerContext(
        session: SessionData,
        isMultiUserRetailer: Boolean = false,
    ): UnimplementedLayoutCompilerContext {
        val contextRetailerToken = this.retailerToken
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val isMultiUserRetailer: Boolean = isMultiUserRetailer
            override val retailerTokenOptional: Token<RETAILER> = contextRetailerToken
        }.apply { setRequestId("test-request") }
    }
}

private class SduiTestLayoutCalculatorContext(
    retailerToken: Token<RETAILER>,
    displayPage: LayoutElement.DisplayPage,
) : LayoutCalculatorContext() {
    override val retailer: LayoutRetailer = LayoutRetailer()
    override val isApparelRetailer: Boolean = false
    override val daysFromRetailerSignUp: Int = 0
    override val retailerPreSignUpActivity: RetailerPreSignUpActivity? = null

    init {
        setRetailerToken(retailerToken)
        setDisplayPage(displayPage)
    }
}
