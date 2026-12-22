package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.OnClickEventNames.PDP_RECENTLY_VIEWED
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_page.ProductPageRecentlyViewedSduiProducerRecommender.Companion.CAROUSEL_TITLE_STRING_KEY
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.testRecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.pdp.ProductPageSetting.PDP_CAROUSEL_TILE_PARITY_XP_261022
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.ResponsiveFloat
import com.faire.proto.data.Spacing
import com.faire.settings.Settings
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private const val RECOMMENDER_CLASS_NAME = "ProductPageRecentlyViewedSduiProducerRecommender"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageRecentlyViewedSduiProducerRecommenderTest {
    @get:Rule val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val recentlyViewedRecommendationService = mockk<ProductPageRecentlyViewedRecommendationService>()
    private val genericServerDrivenLayoutConverter = mockk<GenericServerDrivenLayoutConverter>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val stringTranslator = mockk<StringTranslator>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val settings = mockk<Settings>()

    private val recommender = ProductPageRecentlyViewedSduiProducerRecommender(
        recentlyViewedRecommendationService = recentlyViewedRecommendationService,
        productCarouselBuilder = testRecommenderProductCarouselBuilder(
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = requestInformationProvider,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = sduiNavigationLinkResolver,
            ),
        ),
        genericServerDrivenLayoutConverter = genericServerDrivenLayoutConverter,
        renderableTileAdaptorResolver = renderableTileAdaptorResolver,
        stringTranslator = stringTranslator,
        carouselTileParityResolver = ProductPageCarouselTileParityResolver(settings),
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val currentProductToken = Token.generate<PRODUCT>()
    private val brandToken = Token.generate<BRAND>()
    private val recentlyViewedTokens = List(5) { Token.generate<PRODUCT>().id }
    private val products = recentlyViewedTokens.map { ProductForEnrichment(token = it.toToken()) }

    init {
        every { stringTranslator.get(any()) } answers { firstArg() }
        every { requestInformationProvider.getIfInScope() } returns null as RequestInformation?
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(any(), any())
        } returns null
        every { settings.get(any<RetailerSessionData>(), PDP_CAROUSEL_TILE_PARITY_XP_261022) } returns false
        every {
            recentlyViewedRecommendationService.resolveProductTokens(
                retailerToken = retailerToken,
                currentProductToken = currentProductToken.id,
            )
        } returns recentlyViewedTokens
    }

    @Test
    fun `produces returns null when the retailer has too few recently viewed products`() {
        every {
            recentlyViewedRecommendationService.resolveProductTokens(any(), any())
        } returns null

        assertThat(recommender.produces(compilerContext())).isNull()
    }

    @Test
    fun `produces carries the platform scoped event name and the resolved tokens`() {
        val result = recommender.produces(compilerContext()) as? ProductPageRecentlyViewedSduiData

        assertThat(result).isNotNull()
        assertThat(result!!.recommenderClassName).isEqualTo(RECOMMENDER_CLASS_NAME)
        assertThat(result.onClickEventName).isEqualTo("web$PDP_RECENTLY_VIEWED")
        assertThat(result.recoveryKeys).isEqualTo(products)
        assertThat(result.type).isEqualTo(ComponentType.PRODUCT_TILE_CAROUSEL)
        assertThat(result.placement).isEqualTo(LayoutElement.Placement.BOTTOM)
    }

    @Test
    fun `convert builds a product carousel with the sentence case title and product page chrome`() {
        givenRecoverableTiles()

        val component = recommender.convert(compilerContext(), carouselData(), batch()).single()

        assertThat(component.loggingData?.componentName).isEqualTo("web$PDP_RECENTLY_VIEWED")
        assertThat(component.carouselComponent!!.title?.text).isEqualTo(CAROUSEL_TITLE_STRING_KEY)
        assertThat(component.carouselComponent!!.tiles.map { it.productWithBrandInfoTile?.product?.product?.token })
            .isEqualTo(recentlyViewedTokens)
        with(component) {
            assertThat(style?.responsiveHorizontalSpacing?.tabletAndAbove).isEqualTo(Spacing.R)
            assertThat(style?.responsiveHorizontalSpacing?.desktopAndAbove).isEqualTo(Spacing.SPACING_NONE)
            assertThat(carouselComponent!!.style?.tileWidth?.fractional?.responsiveTilesPerSlide?.xLargeAndAbove)
                .isNull()
            assertThat(onView).isEmpty()
        }
    }

    @Test
    fun `convert shows six xLarge tiles per slide in the carousel tile parity treatment`() {
        givenRecoverableTiles()
        every { settings.get(any<RetailerSessionData>(), PDP_CAROUSEL_TILE_PARITY_XP_261022) } returns true

        val component = recommender.convert(compilerContext(), carouselData(), batch()).single()

        assertThat(component.carouselComponent!!.style?.tileWidth?.fractional?.responsiveTilesPerSlide)
            .isEqualTo(
                ResponsiveFloat(mobileAndAbove = 2.25f, tabletAndAbove = 4.25f, desktopAndAbove = 5f, xLargeAndAbove = 6f),
            )
        assertThat(component.onView).isEmpty()
    }

    @Test
    fun `convert returns no component when no tiles recover`() {
        givenRecoverableTiles()
        val batch = batch()
        every { batch.recoverProductTiles(products) } returns mapOf()

        assertThat(recommender.convert(compilerContext(), carouselData(), batch)).isEmpty()
    }

    @Test
    fun `convert adapts tiles to renderable product tiles when the evaluate gate is on`() {
        givenRecoverableTiles()
        val adaptor = mockk<LoggedInRenderableProductTileAdaptor>()
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
            )
        } returns adaptor
        every { adaptor.adapt(any(), any()) } returns mockk(relaxed = true)

        val component = recommender.convert(compilerContext(), carouselData(), batch()).single()

        assertThat(component.carouselComponent!!.tiles).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNotNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
        }
    }

    @Test
    fun `convert serves the legacy LayoutElement when the compiler asks for it`() {
        givenRecoverableTiles()
        val conversionInputs = mutableListOf<LayoutElementConversionInput>()
        every {
            genericServerDrivenLayoutConverter.createLayoutElementConversionInput(any(), any())
        } answers {
            val conversionInput = LayoutElementConversionInput(layoutElement = firstArg())
            conversionInputs.add(conversionInput)
            conversionInput
        }
        val context = compilerContext().apply { setConvertToLegacyLayoutElementComponents(true) }

        val component = recommender.convert(context, carouselData(), batch()).single()

        assertThat(component.carouselComponent).isNull()
        with(conversionInputs.single().layoutElement) {
            assertThat(type).isEqualTo(LayoutElement.Type.PRODUCT_TILE_CAROUSEL)
            assertThat(placement).isEqualTo(LayoutElement.Placement.BOTTOM)
            assertThat(mainText).isEqualTo(CAROUSEL_TITLE_STRING_KEY)
            assertThat(onClickEventName).isEqualTo("web$PDP_RECENTLY_VIEWED")
            assertThat(tokens).isEqualTo(recentlyViewedTokens)
            assertThat(layoutElementData.map { it.leanProductWithBrandTile?.product?.product?.token })
                .isEqualTo(recentlyViewedTokens)
        }
    }

    private fun carouselData(): ProductPageRecentlyViewedSduiData = ProductPageRecentlyViewedSduiData(
        recommenderClassName = RECOMMENDER_CLASS_NAME,
        onClickEventName = "web$PDP_RECENTLY_VIEWED",
        recoveryKeys = products,
    )

    private fun batch(): TileBatch {
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns products.associateWith { product ->
            EnrichedProductTile(
                productTile = ProductTileData(
                    product = ProductTileData.Product(
                        token = product.token.id,
                        brandToken = brandToken.id,
                    ),
                ),
                brand = LeanProductTile.Brand(token = brandToken.id),
                quickAddProductTile = null,
            )
        }
        return batch
    }

    private fun givenRecoverableTiles() {
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.productPage(any(), any()) } returns HttpUrl.Builder()
            .scheme("https")
            .host("faire.com")
            .build()
    }

    private fun compilerContext(): UnimplementedLayoutCompilerContext {
        val session = mockk<RetailerSessionData>(relaxed = true)
        every { session.retailerToken } returns retailerToken
        every { session.isLoggedOut } returns false
        val requestInformation = mockk<RequestInformation>(relaxed = true)
        every { requestInformation.platformId } returns "web"

        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val retailerTokenOptional: Token<RETAILER> =
                this@ProductPageRecentlyViewedSduiProducerRecommenderTest.retailerToken
            override val requestInformation: RequestInformation = requestInformation
        }.apply {
            setRequestId("request-id")
            setIdentifier(currentProductToken.id)
            setPlatform(LayoutElement.Platform.WEB)
            setProduct(LayoutProduct(token = currentProductToken.id))
        }
    }
}
