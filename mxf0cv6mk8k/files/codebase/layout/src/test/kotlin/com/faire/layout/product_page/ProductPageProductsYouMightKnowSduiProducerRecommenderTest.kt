package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toDateTime
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.OnClickEventNames.PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.ProductsYouMightKnowRecommendationService
import com.faire.layout.recommendations.sdui.RecommendationSubtitle
import com.faire.layout.recommendations.sdui.RecommendationSubtitleResolver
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
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Spacing
import com.faire.proto.layout.LayoutRetailer
import com.faire.settings.Settings
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private const val RECOMMENDER_CLASS_NAME = "ProductPageProductsYouMightKnowSduiProducerRecommender"
private const val CAROUSEL_TITLE = "Products you might know"
private const val RETAILER_CREATED_AT_MILLIS = 1_000L
private const val EXPLANATION = "Similar to what you already carry"
private val ASSIGN_ACTION = Action(assignSetting = AssignSettingAction(settingName = "PDP_REC_SUBTITLES_261105"))

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageProductsYouMightKnowSduiProducerRecommenderTest {
    @get:Rule val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val productsYouMightKnowRecommendationService = mockk<ProductsYouMightKnowRecommendationService>()
    private val genericServerDrivenLayoutConverter = mockk<GenericServerDrivenLayoutConverter>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val settings = mockk<Settings>()
    private val stringTranslator = mockk<StringTranslator>()
    private val recommendationSubtitleResolver = mockk<RecommendationSubtitleResolver> {
        every { resolve(any(), any()) } returns RecommendationSubtitle(text = null, onView = listOf())
    }

    private var buyModeTreatment: BuyModePdpTreatment = BuyModePdpTreatment.Ineligible
    private var retrievals = 0

    private val recommender = ProductPageProductsYouMightKnowSduiProducerRecommender(
        productsYouMightKnowRecommendationService = productsYouMightKnowRecommendationService,
        productCarouselBuilder = testRecommenderProductCarouselBuilder(
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = requestInformationProvider,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = sduiNavigationLinkResolver,
            ),
        ),
        genericServerDrivenLayoutConverter = genericServerDrivenLayoutConverter,
        renderableTileAdaptorResolver = renderableTileAdaptorResolver,
        carouselTileParityResolver = ProductPageCarouselTileParityResolver(settings),
        recommendationSubtitleResolver = recommendationSubtitleResolver,
        stringTranslator = stringTranslator,

    )

    private val retailerToken = Token.generate<RETAILER>()
    private val currentProductToken = Token.generate<PRODUCT>()
    private val brandToken = Token.generate<BRAND>()
    private val recommendedProductTokens = List(3) { Token.generate<PRODUCT>() }
    private val products = recommendedProductTokens.map { ProductForEnrichment(token = it) }
    private val componentName = "web_$PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX"

    init {
        buyModeTreatment = BuyModePdpTreatment.Ineligible
        every { requestInformationProvider.getIfInScope() } returns null as RequestInformation?
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(any(), any())
        } returns null
        every { settings.get(any<RetailerSessionData>(), PDP_CAROUSEL_TILE_PARITY_XP_261022) } returns false
        every {
            productsYouMightKnowRecommendationService.resolveCarousel(
                retailerToken = retailerToken,
                retailerCreatedAtMillis = RETAILER_CREATED_AT_MILLIS,
                platformId = "web",
                currentProductToken = currentProductToken,
            )
        } answers {
            retrievals++
            ProductsYouMightKnowRecommendationService.Carousel(
                mainText = CAROUSEL_TITLE,
                onClickEventName = componentName,
                productTokens = recommendedProductTokens,
            )
        }
    }

    @Test
    fun `missing treatment retains legacy carousel data without exposure`() {
        givenRecoverableTiles()
        val data = recommender.produces(compilerContext(), buyModeTreatment = null) as ProductPageProductsYouMightKnowSduiData
        val component = recommender.convert(compilerContext(), data, batch()).single()
        assertThat(data.buyModeTreatment).isEqualTo(BuyModePdpTreatment.Ineligible)
        assertThat(component.onView).isEmpty()
    }

    @Test
    fun `new-to-brand control retains carousel data`() {
        buyModeTreatment = BuyModePdpTreatment.Control(BuyModeJourney.NewToBrand)

        assertThat(recommender.produces(compilerContext(), buyModeTreatment = buyModeTreatment)).isNotNull()
    }

    @Test
    fun `returning control retains carousel data`() {
        buyModeTreatment = BuyModePdpTreatment.Control(
            BuyModeJourney.Returning(RETAILER_CREATED_AT_MILLIS.toDateTime()),
        )

        assertThat(recommender.produces(compilerContext(), buyModeTreatment = buyModeTreatment)).isNotNull()
    }

    @Test
    fun `control renders the carousel with Buy Mode assignment on view`() {
        buyModeTreatment = BuyModePdpTreatment.Control(BuyModeJourney.NewToBrand)
        givenRecoverableTiles()

        val component = recommender.convert(compilerContext(), carouselData(), batch()).single()

        BuyModePdpExposureAssertions.assertAssignedOnView(component)
    }

    @Test
    fun `unknown treatment retains carousel data without assignment on view`() {
        buyModeTreatment = BuyModePdpTreatment.Treatment(
            BuyModeJourney.Unknown(BuyModeJourneyUnknownReason.LOOKUP_FAILED),
        )
        givenRecoverableTiles()

        assertThat(recommender.produces(compilerContext(), buyModeTreatment = buyModeTreatment)).isNotNull()
        val component = recommender.convert(compilerContext(), carouselData(), batch()).single()

        assertThat(component.onView).isEmpty()
    }

    @Test
    fun `known new-to-brand treatment suppresses before recommendation retrieval`() {
        buyModeTreatment = BuyModePdpTreatment.Treatment(BuyModeJourney.NewToBrand)

        assertThat(recommender.produces(compilerContext(), buyModeTreatment = buyModeTreatment)).isNull()
        assertThat(retrievals).isEqualTo(0)
    }

    @Test
    fun `known returning treatment suppresses before recommendation retrieval`() {
        buyModeTreatment = BuyModePdpTreatment.Treatment(
            BuyModeJourney.Returning(RETAILER_CREATED_AT_MILLIS.toDateTime()),
        )

        assertThat(recommender.produces(compilerContext(), buyModeTreatment = buyModeTreatment)).isNull()
        assertThat(retrievals).isEqualTo(0)
    }

    @Test
    fun `produces returns null for a logged out session`() {
        assertThat(recommender.produces(compilerContext(isLoggedOut = true), buyModeTreatment = buyModeTreatment)).isNull()
    }

    @Test
    fun `produces returns null when the retailer sign up date is unknown`() {
        assertThat(recommender.produces(compilerContext(retailerCreatedAtMillis = null), buyModeTreatment = buyModeTreatment)).isNull()
    }

    @Test
    fun `produces returns null when the shared service finds the retailer ineligible`() {
        every {
            productsYouMightKnowRecommendationService.resolveCarousel(any(), any(), any(), any())
        } returns null

        assertThat(recommender.produces(compilerContext(), buyModeTreatment = buyModeTreatment)).isNull()
    }

    @Test
    fun `produces carries the shared service copy, event name, and recommendations`() {
        val result = recommender.produces(compilerContext(), buyModeTreatment = buyModeTreatment) as? ProductPageProductsYouMightKnowSduiData

        assertThat(result).isNotNull()
        assertThat(result!!.recommenderClassName).isEqualTo(RECOMMENDER_CLASS_NAME)
        assertThat(result.onClickEventName).isEqualTo(componentName)
        assertThat(result.mainText).isEqualTo(CAROUSEL_TITLE)
        assertThat(result.recoveryKeys).isEqualTo(products)
        assertThat(result.type).isEqualTo(ComponentType.PRODUCT_TILE_CAROUSEL)
        assertThat(result.placement).isEqualTo(LayoutElement.Placement.BOTTOM)
    }

    @Test
    fun `convert builds a product carousel with the shared title and product page chrome`() {
        givenRecoverableTiles()

        val component = recommender.convert(compilerContext(), carouselData(), batch()).single()

        assertThat(component.loggingData?.componentName).isEqualTo(componentName)
        assertThat(component.carouselComponent!!.title?.text).isEqualTo(CAROUSEL_TITLE)
        assertThat(component.carouselComponent!!.tiles.map { it.productWithBrandInfoTile?.product?.product?.token })
            .isEqualTo(recommendedProductTokens.map { it.id })
        with(component) {
            assertThat(style?.responsiveHorizontalSpacing?.tabletAndAbove).isEqualTo(Spacing.R)
            assertThat(style?.responsiveHorizontalSpacing?.desktopAndAbove).isEqualTo(Spacing.SPACING_NONE)
            assertThat(carouselComponent!!.style?.tileWidth?.fractional?.responsiveTilesPerSlide?.xLargeAndAbove)
                .isNull()
            assertThat(carouselComponent!!.subTitle).isNull()
            assertThat(onView).isEmpty()
        }
    }

    @Test
    fun `convert adds the explanation subtitle and assigns the experiment on view`() {
        givenRecoverableTiles()
        every { stringTranslator.get("layout.api.products_you_might_know_carousel.explanation") } returns EXPLANATION
        every { recommendationSubtitleResolver.resolve(any(), any()) } answers {
            secondArg<() -> String?>().invoke()
            RecommendationSubtitle(text = EXPLANATION, onView = listOf(ASSIGN_ACTION))
        }

        val component = recommender.convert(compilerContext(), carouselData(), batch()).single()

        assertThat(component.carouselComponent!!.subTitle!!.text).isEqualTo(EXPLANATION)
        assertThat(component.onView).containsExactly(ASSIGN_ACTION)
    }

    @Test
    fun `convert shows six xLarge tiles per slide in the carousel tile parity treatment`() {
        givenRecoverableTiles()
        every { settings.get(any<RetailerSessionData>(), PDP_CAROUSEL_TILE_PARITY_XP_261022) } returns true

        val component = recommender.convert(compilerContext(), carouselData(), batch()).single()

        assertThat(component.carouselComponent!!.style?.tileWidth?.fractional?.responsiveTilesPerSlide?.xLargeAndAbove)
            .isEqualTo(6f)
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
            assertThat(mainText).isEqualTo(CAROUSEL_TITLE)
            assertThat(onClickEventName).isEqualTo(componentName)
            assertThat(tokens).isEqualTo(recommendedProductTokens.map { it.id })
            assertThat(layoutElementData.map { it.leanProductWithBrandTile?.product?.product?.token })
                .isEqualTo(recommendedProductTokens.map { it.id })
        }
    }

    @Test
    fun `legacy control carries Buy Mode assignment on view`() {
        buyModeTreatment = BuyModePdpTreatment.Control(BuyModeJourney.NewToBrand)
        assertLegacyBuyModeAssignment()
    }

    @Test
    fun `legacy unknown treatment has no Buy Mode assignment on view`() {
        buyModeTreatment = BuyModePdpTreatment.Treatment(
            BuyModeJourney.Unknown(BuyModeJourneyUnknownReason.LOOKUP_FAILED),
        )
        givenRecoverableTiles()
        every { genericServerDrivenLayoutConverter.createLayoutElementConversionInput(any(), any()) } answers {
            LayoutElementConversionInput(layoutElement = firstArg())
        }
        val context = compilerContext().setConvertToLegacyLayoutElementComponents(true)
        val component = recommender.convert(context, carouselData(), batch()).single()
        assertThat(component.layoutElement!!.layoutElementDataAssignSettingsOnClientView).isEmpty()
    }

    private fun assertLegacyBuyModeAssignment() {
        givenRecoverableTiles()
        every { genericServerDrivenLayoutConverter.createLayoutElementConversionInput(any(), any()) } answers {
            LayoutElementConversionInput(layoutElement = firstArg())
        }
        val context = compilerContext().setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, carouselData(), batch()).single()

        BuyModePdpExposureAssertions.assertLegacyAssignedOnView(component)
    }

    private fun carouselData(): ProductPageProductsYouMightKnowSduiData = ProductPageProductsYouMightKnowSduiData(
        buyModeTreatment = buyModeTreatment,
        recommenderClassName = RECOMMENDER_CLASS_NAME,
        onClickEventName = componentName,
        mainText = CAROUSEL_TITLE,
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

    private fun compilerContext(
        isLoggedOut: Boolean = false,
        retailerCreatedAtMillis: Long? = RETAILER_CREATED_AT_MILLIS,
    ): UnimplementedLayoutCompilerContext {
        val session = mockk<RetailerSessionData>(relaxed = true)
        every { session.retailerToken } returns retailerToken
        every { session.isLoggedOut } returns isLoggedOut
        val requestInformation = mockk<RequestInformation>(relaxed = true)
        every { requestInformation.platformId } returns "web"
        val layoutRetailer = retailerCreatedAtMillis?.let { LayoutRetailer(createdAtMillis = it) }

        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val retailerTokenOptional: Token<RETAILER> =
                this@ProductPageProductsYouMightKnowSduiProducerRecommenderTest.retailerToken
            override val requestInformation: RequestInformation = requestInformation
            override val retailer: LayoutRetailer? = layoutRetailer
        }.apply {
            setRequestId("request-id")
            setIdentifier(currentProductToken.id)
            setPlatform(LayoutElement.Platform.WEB)
            setProduct(LayoutProduct(token = currentProductToken.id))
        }
    }
}
