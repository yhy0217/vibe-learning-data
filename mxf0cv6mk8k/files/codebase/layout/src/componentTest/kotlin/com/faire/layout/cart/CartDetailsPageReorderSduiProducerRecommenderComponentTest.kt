package com.faire.layout.cart

import com.faire.brand.shop_preferences.ShopPreferencesFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.cache.FakeCaffeineProviderModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.SessionData
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.layout.CartRecommendationSetting.CART_PAGE_REORDER_CAROUSEL_ENABLED_260407
import com.faire.layout.CartRecommendationSetting.CART_PAGE_REORDER_CAROUSEL_MIN_PRODUCTS
import com.faire.layout.CartRecommendationSetting.CART_PAGE_REORDER_CAROUSEL_REORDER_LOOKBACK_DAYS
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutComponentTestModule
import com.faire.layout.OnClickEventNames.CART_PAGE_REORDER_PRODUCTS_ASSIGNMENT
import com.faire.layout.OnClickEventNames.CHECKOUT_BRAND_REORDER_PRODUCTS
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TestLayoutElementEnricherModule
import com.faire.layout_compiler.TileBatch
import com.faire.localization.NoopStringTranslator
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.proto.data.ShopPreferences
import com.faire.proto.layout.LayoutRetailer
import com.faire.recommendations.recommenders.product.ranker_applier.InferenceBrandPageProductsRankerApplier
import com.faire.settings.FakeAudienceProfileLookupModule
import com.faire.settings.SettingsMutator
import com.faire.settings.TestSettingsModule
import com.faire.test.DefaultFaireTestModule
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
internal class CartDetailsPageReorderSduiProducerRecommenderComponentTest {
    private val mockCartReorderFetchService = mockk<CartReorderFetchService>()
    private val rankerApplierFactoryStub = mockk<InferenceBrandPageProductsRankerApplier.Factory>()
    private val rankerApplierStub = mockk<InferenceBrandPageProductsRankerApplier>()
    private val mockCarouselBuilder = mockk<RecommenderProductCarouselBuilder>()
    private val shopPreferencesFetcherStub = mockk<ShopPreferencesFetcher>()
    private val renderableTileAdaptorResolverStub = mockk<RenderableProductTileAdaptorResolver>()

    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(LayoutComponentTestModule(installSettingsModules = false))
            install(DefaultFaireTestModule())
            install(ActionScopedRequestInformationModule)
            install(ActionScopedHttpServletRequestModule)
            install(FakeAudienceProfileLookupModule)
            install(FakeCaffeineProviderModule())
            install(TestSessionDataProviderModule())
            install(TestSettingsModule())
            install(TestLayoutElementEnricherModule)
            bind<GenericServerDrivenLayoutConverter>().toInstance(mockk())
            bind<StringTranslator>().to<NoopStringTranslator>()
            bind<Transactor>().toInstance(mockk(relaxed = true))
            bind<ShopPreferencesFetcher>().toInstance(shopPreferencesFetcherStub)
            bind<CartReorderFetchService>().toInstance(mockCartReorderFetchService)
            bind<InferenceBrandPageProductsRankerApplier.Factory>().toInstance(rankerApplierFactoryStub)
            bind<RecommenderProductCarouselBuilder>().toInstance(mockCarouselBuilder)
            bind<RenderableProductTileAdaptorResolver>().toInstance(renderableTileAdaptorResolverStub)
        }
    }

    @Inject private lateinit var recommender: CartDetailsPageReorderSduiProducerRecommender
    @Inject private lateinit var settingsMutator: SettingsMutator

    private val retailerToken: Token<RETAILER> = Token.generate()
    private val brandToken: Token<BRAND> = Token.generate()

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(CART_PAGE_REORDER_CAROUSEL_REORDER_LOOKBACK_DAYS, 0)
        settingsMutator.writeSingleValue(CART_PAGE_REORDER_CAROUSEL_MIN_PRODUCTS, 1)
        settingsMutator.writeSingleValue(CART_PAGE_REORDER_CAROUSEL_ENABLED_260407, true)

        every { shopPreferencesFetcherStub.get(any<Token<BRAND>>()) } returns ShopPreferences(shouldShowVerticalImage = false)
        every {
            renderableTileAdaptorResolverStub.getRetailerSettingRenderableTileAdaptorOrNull(any(), any())
        } returns null
        every { rankerApplierFactoryStub.create(any(), any()) } returns rankerApplierStub
        every { mockCartReorderFetchService.fetchPreviouslyOrderedCandidates(any(), any()) } returns fetchResult()
        every { mockCartReorderFetchService.removeProductTokensAlreadyInCart(any(), any(), any()) } answers {
            firstArg<List<String>>()
        }
    }

    // ---- produces() ----

    @Test
    fun `produces - returns null when retailer token is missing`() {
        val result = (recommender.produces(compilerContext(withRetailerToken = false)) as? CartDetailsPageReorderSduiData)

        assertThat(result).isNull()
    }

    @Test
    fun `produces - returns null when brand token missing from identifier`() {
        val result = (recommender.produces(compilerContext(identifier = retailerToken.id)) as? CartDetailsPageReorderSduiData)

        assertThat(result).isNull()
    }

    @Test
    fun `produces - returns null when no eligible products (service below min)`() {
        every { mockCartReorderFetchService.fetchPreviouslyOrderedCandidates(any(), any()) } returns null

        val result = (recommender.produces(compilerContext()) as? CartDetailsPageReorderSduiData)

        assertThat(result).isNull()
    }

    @Test
    fun `produces - returns data with eligible product tokens`() {
        val product1 = Token.generate<PRODUCT>()
        val product2 = Token.generate<PRODUCT>()
        every { mockCartReorderFetchService.fetchPreviouslyOrderedCandidates(any(), any()) } returns fetchResult(
            linkedSetOf(product1, product2),
        )
        every { rankerApplierStub.rank(any(), any()) } answers { firstArg() }

        val result = (recommender.produces(compilerContext()) as? CartDetailsPageReorderSduiData)

        assertThat(result).isNotNull()
        assertThat(result!!.recoveryKeys.map { it.token })
            .containsExactlyInAnyOrder(product1.id.toToken(), product2.id.toToken())
    }

    @Test
    fun `produces - onClickEventName is CHECKOUT_BRAND_REORDER_PRODUCTS`() {
        every { rankerApplierStub.rank(any(), any()) } answers { firstArg() }

        val result = (recommender.produces(compilerContext()) as? CartDetailsPageReorderSduiData)

        assertThat(result!!.onClickEventName).isEqualTo(CHECKOUT_BRAND_REORDER_PRODUCTS)
    }

    @Test
    fun `produces - brandPagePath is set to previously ordered brand page relative URL`() {
        every { rankerApplierStub.rank(any(), any()) } answers { firstArg() }

        val result = (recommender.produces(compilerContext()) as? CartDetailsPageReorderSduiData)

        assertThat(result!!.brandPagePath)
            .isEqualTo("/brand/${brandToken.id}?reorder=true&scrollToGrid=true")
    }

    @Test
    fun `produces - returns data with localized text when retailer is unavailable`() {
        every { rankerApplierStub.rank(any(), any()) } answers { firstArg() }

        val result = (recommender.produces(compilerContext(withRetailer = false)) as? CartDetailsPageReorderSduiData)

        assertThat(result).isNotNull()
        assertThat(result!!.mainText).isEqualTo(NoopStringTranslator().get("layout.cart.reorder_carousel.title"))
        assertThat(result.ctaText).isEqualTo(NoopStringTranslator().get("layout.cart.reorder_carousel.cta"))
        assertThat(result.showVerticalImagery).isFalse()
    }

    @Test
    fun `produces - applies inference ranking order`() {
        val product1 = Token.generate<PRODUCT>()
        val product2 = Token.generate<PRODUCT>()
        val product3 = Token.generate<PRODUCT>()
        every { mockCartReorderFetchService.fetchPreviouslyOrderedCandidates(any(), any()) } returns fetchResult(
            linkedSetOf(product1, product2, product3),
        )
        every { rankerApplierStub.rank(any(), any()) } returns listOf(product3, product1, product2)

        val result = (recommender.produces(compilerContext()) as? CartDetailsPageReorderSduiData)

        assertThat(result!!.recoveryKeys.map { it.token })
            .containsExactly(product3.id.toToken(), product1.id.toToken(), product2.id.toToken())
    }

    @Test
    fun `produces - falls back to fetched token order when inference ranker throws`() {
        val newest = Token.generate<PRODUCT>()
        val middle = Token.generate<PRODUCT>()
        val oldest = Token.generate<PRODUCT>()
        every { mockCartReorderFetchService.fetchPreviouslyOrderedCandidates(any(), any()) } returns fetchResult(
            linkedSetOf(newest, middle, oldest),
        )
        every { rankerApplierStub.rank(any(), any()) } throws RuntimeException("inference unavailable")

        val result = (recommender.produces(compilerContext()) as? CartDetailsPageReorderSduiData)

        assertThat(result!!.recoveryKeys.map { it.token })
            .containsExactly(newest.id.toToken(), middle.id.toToken(), oldest.id.toToken())
    }

    @Test
    fun `produces - reads vertical imagery preference live`() {
        every { shopPreferencesFetcherStub.get(brandToken) } returns ShopPreferences(shouldShowVerticalImage = true)
        every { rankerApplierStub.rank(any(), any()) } answers { firstArg() }

        val result = (recommender.produces(compilerContext()) as? CartDetailsPageReorderSduiData)

        assertThat(result!!.showVerticalImagery).isTrue()
    }

    @Test
    fun `produces - returns null when cart filtering reduces count below minimum`() {
        every { rankerApplierStub.rank(any(), any()) } answers { firstArg() }
        every { mockCartReorderFetchService.removeProductTokensAlreadyInCart(any(), any(), any()) } returns null

        val result = (recommender.produces(compilerContext()) as? CartDetailsPageReorderSduiData)

        assertThat(result).isNull()
    }

    // ---- convert() ----

    @Test
    fun `convert - treatment returns carousel with reorder carousel experiment assignment`() {
        val fakeComponent = com.faire.proto.data.Component()
        every {
            mockCarouselBuilder.buildProductCarousel(
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                tileRendering = any(),
            )
        } returns listOf(fakeComponent)

        val result = recommender.convert(compilerContext(), fakeData(), TileBatch.EMPTY)

        assertThat(result).hasSize(1)
        assertThat(result.single().onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(CART_PAGE_REORDER_CAROUSEL_ENABLED_260407.name)
    }

    @Test
    fun `convert - control returns invisible assignment spacer without carousel`() {
        settingsMutator.writeSingleValue(CART_PAGE_REORDER_CAROUSEL_ENABLED_260407, false)

        val result = recommender.convert(compilerContext(), fakeData(), TileBatch.EMPTY)

        assertThat(result).hasSize(1)
        assertThat(result.single().carouselComponent).isNull()
        assertThat(result.single().spacerComponent).isNotNull()
        assertThat(result.single().loggingData?.componentName).isEqualTo(CART_PAGE_REORDER_PRODUCTS_ASSIGNMENT)
        assertThat(result.single().onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(CART_PAGE_REORDER_CAROUSEL_ENABLED_260407.name)
    }

    // ---- helpers ----

    private fun buildIdentifier(): String = CartDetailsLayoutCompiler.buildIdentifier(retailerToken, brandToken)

    private fun compilerContext(
        identifier: String? = buildIdentifier(),
        withRetailer: Boolean = true,
        withRetailerToken: Boolean = true,
    ): LayoutCompilerContext {
        val sessionDataMock = mockk<SessionData>()
        every { sessionDataMock.retailerToken } returns retailerToken
        val ctx = mockk<LayoutCompilerContext>()
        every { ctx.sessionData } returns sessionDataMock
        every { ctx.retailerTokenOptional } returns if (withRetailerToken) retailerToken else null
        every { ctx.identifier } returns identifier
        every { ctx.requestId } returns "test-request-id"
        every { ctx.layoutCompiler } returns null
        every { ctx.retailer } returns if (withRetailer) {
            LayoutRetailer(token = retailerToken.id, countryCode = "USA")
        } else {
            null
        }
        return ctx
    }

    private fun fetchResult(
        products: Set<Token<PRODUCT>> = linkedSetOf(Token.generate(), Token.generate()),
    ): CartReorderFetchService.CandidateResult =
        CartReorderFetchService.CandidateResult(
            candidateTokens = products,
            layoutRetailer = LayoutRetailer(token = retailerToken.id, countryCode = "USA"),
        )

    private fun fakeData(): CartDetailsPageReorderSduiData =
        CartDetailsPageReorderSduiData(
            recommenderClassName = recommender.getRecommenderClassName(),
            onClickEventName = CHECKOUT_BRAND_REORDER_PRODUCTS,
            recoveryKeys = listOf(Token.generate<PRODUCT>(), Token.generate<PRODUCT>()).map { ProductForEnrichment(token = it) },
            brandPagePath = "/brand/${brandToken.id}?reorder=true&scrollToGrid=true",
            mainText = "Fake Main Text",
            ctaText = "Fake Cta Text",
            showVerticalImagery = null,
        )
}
