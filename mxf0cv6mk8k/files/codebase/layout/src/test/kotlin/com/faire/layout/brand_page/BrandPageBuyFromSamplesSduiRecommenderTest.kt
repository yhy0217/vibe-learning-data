package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.ProductForEnrichment
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorContext
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.BuyFromSamplesRecommendationService
import com.faire.layout.recommendations.sdui.testRecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.BrandPageLayoutRequest
import com.faire.proto.data.BrandPageLayoutRequest.CarouselsToReturn.NOT_BOTTOM_CAROUSELS
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage.BRAND_PAGE
import com.faire.proto.data.QuickAddProductTile
import com.faire.proto.data.ResponsiveFloat
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.data.Tile.ProductTileVariant.EVALUATE_TILE
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileBrandInfoSection
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SAMPLES_RETAILER)
internal class BrandPageBuyFromSamplesSduiRecommenderTest {
    private val buyFromSamplesRecommendationService = mockk<BuyFromSamplesRecommendationService>()
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val genericServerDrivenLayoutConverter = mockk<GenericServerDrivenLayoutConverter>()
    private val stringTranslator = mockk<StringTranslator>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val renderableTileAdaptor = mockk<LoggedInRenderableProductTileAdaptor>()
    private val renderableAdaptorContexts = mutableListOf<RenderableProductTileAdaptorContext>()
    private val settings = mockk<Settings>()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val builderRetailerSession = mockk<RetailerSessionData>(relaxed = true)

    init {
        every { sessionDataProvider.get() } returns builderRetailerSession
        stubSlateCarouselSetting(enabled = false)
        every { requestInformationProvider.getIfInScope() } returns null
        every { stringTranslator.get("layout.brand_page_buy_from_samples.main_text") } returns
            "Products you recently sampled"
        every { genericServerDrivenLayoutConverter.createLayoutElementConversionInput(any(), any()) } answers {
            LayoutElementConversionInput(layoutElement = firstArg())
        }
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
            )
        } returns null
        every {
            renderableTileAdaptor.adapt(any(), capture(renderableAdaptorContexts))
        } answers {
            RenderableProductTile(
                brandInfo = RenderableProductTileBrandInfoSection(),
                metadata = RenderableProductTileMetadata(productToken = firstArg<ProductTileData>().product?.token),
            )
        }
    }

    private val recommender = BrandPageBuyFromSamplesSduiRecommender(
        buyFromSamplesRecommendationService = buyFromSamplesRecommendationService,
        productCarouselBuilder = testRecommenderProductCarouselBuilder(
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = requestInformationProvider,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = sduiNavigationLinkResolver,
            ),
            settings = settings,
            sessionDataProvider = sessionDataProvider,
        ),
        genericServerDrivenLayoutConverter = genericServerDrivenLayoutConverter,
        renderableTileAdaptorResolver = renderableTileAdaptorResolver,
        stringTranslator = stringTranslator,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val productTokens = List(2) { Token.generate<PRODUCT>() }

    @Test
    fun `produces returns null when service returns no carousel`() {
        val context = compilerContext(session = retailerSession())
        every {
            buyFromSamplesRecommendationService.resolveCarousel(
                retailerToken = retailerToken,
                brandToken = brandToken,
                retailerSessionData = any(),
                useLeanProductTiles = true,
            )
        } returns null

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces returns updated data populated from the shared service`() {
        val context = compilerContext(session = retailerSession())
        val carousel = BuyFromSamplesRecommendationService.Carousel(
            productTokens = productTokens,
            carouselType = LayoutElement.Type.HIGHLIGHTED_PRODUCTS_CAROUSEL,
        )
        every {
            buyFromSamplesRecommendationService.resolveCarousel(
                retailerToken = retailerToken,
                brandToken = brandToken,
                retailerSessionData = any(),
                useLeanProductTiles = true,
            )
        } returns carousel

        assertThat(recommender.produces(context)).isEqualTo(
            BrandPageBuyFromSamplesUpdatedData(
                recommenderClassName = "BrandPageBuyFromSamplesSduiRecommender",
                onClickEventName = "brand_page_buy_from_samples",
                recoveryKeys = productTokens.map { ProductForEnrichment(token = it) },
                carouselType = LayoutElement.Type.HIGHLIGHTED_PRODUCTS_CAROUSEL,
            ),
        )
    }

    @Test
    fun `convert returns empty when no tiles can be recovered from the batch`() {
        val data = BrandPageBuyFromSamplesUpdatedData(
            recommenderClassName = "BrandPageBuyFromSamplesSduiRecommender",
            onClickEventName = "brand_page_buy_from_samples",
            recoveryKeys = productTokens.map { ProductForEnrichment(token = it) },
        )

        val components = recommender.convert(compilerContext(session = retailerSession()), data, TileBatch.EMPTY)

        assertThat(components).isEmpty()
    }

    @Test
    fun `convert wraps recovered tiles in a CarouselComponent with the localized title and logging`() {
        val component = convertCarousel()

        assertThat(component.carouselComponent).isNotNull()
        assertThat(component.carouselComponent!!.title?.text)
            .isEqualTo("Products you recently sampled")
        assertThat(component.loggingData?.componentName).isEqualTo("brand_page_buy_from_samples")
        assertThat(component.carouselComponent!!.tiles).hasSize(productTokens.size)
    }

    @Test
    fun `convert keeps legacy evaluate tiles without brand info when the renderable gate is off`() {
        val tiles = convertCarousel().carouselComponent!!.tiles

        assertThat(tiles).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNull()
            assertThat(tile.productTile!!.variant).isEqualTo(EVALUATE_TILE)
            assertThat(tile.productTile!!.brandInfo).isNull()
        }
    }

    @Test
    fun `convert emits renderable tiles without brand info when the retailer is in the evaluate treatment`() {
        enableRenderableTile()

        val tiles = convertCarousel().carouselComponent!!.tiles

        assertThat(tiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.renderableProductTile!!.brandInfo).isNull()
        }
        assertThat(tiles.map { it.renderableProductTile!!.metadata!!.productToken })
            .containsExactlyElementsOf(productTokens.map { it.id })
    }

    @Test
    fun `convert hands the evaluate variant to the renderable adaptor`() {
        enableRenderableTile()

        convertCarousel()

        assertThat(renderableAdaptorContexts).hasSize(productTokens.size)
        assertThat(renderableAdaptorContexts.map { it.variant }).containsOnly(EVALUATE_TILE)
    }

    @Test
    fun `convert leaves the carousel chrome untouched when the renderable gate flips`() {
        val legacyCarousel = convertCarousel().carouselComponent!!

        enableRenderableTile()
        val renderableCarousel = convertCarousel().carouselComponent!!

        assertThat(renderableCarousel.title).isEqualTo(legacyCarousel.title)
        assertThat(renderableCarousel.style).isEqualTo(legacyCarousel.style)
    }

    @Test
    fun `convert uses the standard tile width on gen-1 web`() {
        val carousel = convertCarousel().carouselComponent!!

        assertThat(carousel.style!!.tileWidth!!.fractional!!.responsiveTilesPerSlide).isEqualTo(
            ResponsiveFloat(mobileAndAbove = 2.25f, tabletAndAbove = 4.25f, desktopAndAbove = 5f, xLargeAndAbove = 6f),
        )
        assertThat(carousel.style!!.loopBehavior).isNotNull()
        assertThat(carousel.style!!.navigationControl).isNotNull()
        assertThat(carousel.itemsPerView).isNull()
    }

    @Test
    fun `convert uses the standard tile width on gen-1 mobile app`() {
        val carousel = convertCarousel(platform = LayoutElement.Platform.APP).carouselComponent!!

        assertThat(carousel.style!!.tileWidth!!.fractional!!.responsiveTilesPerSlide).isEqualTo(
            ResponsiveFloat(mobileAndAbove = 2.25f, tabletAndAbove = 4.25f, desktopAndAbove = 5f, xLargeAndAbove = 6f),
        )
    }

    @Test
    fun `convert maps the standard width to itemsPerView 2 4 5 6 with a quarter-item peek when the slate setting is on`() {
        stubSlateCarouselSetting(enabled = true)

        val component = convertCarousel()

        with(component.carouselComponent!!) {
            assertThat(header_!!.title).isEqualTo("Products you recently sampled")
            assertThat(itemsPerView).isEqualTo(
                ResponsiveInt(mobileAndAbove = 2, tabletAndAbove = 4, desktopAndAbove = 5, xLargeAndAbove = 6),
            )
            assertThat(peekNextPercent).isEqualTo(0.25f)
            assertThat(title).isNull()
            assertThat(style).isNull()
        }
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(SDUI_SLATE_CAROUSEL_261006.name)
    }

    @Test
    fun `convert maps mobile app carousels to the standard peeking Slate sizing when the slate setting is on`() {
        stubSlateCarouselSetting(enabled = true)

        val carousel = convertCarousel(platform = LayoutElement.Platform.APP).carouselComponent!!

        assertThat(carousel.itemsPerView).isEqualTo(
            ResponsiveInt(mobileAndAbove = 2, tabletAndAbove = 4, desktopAndAbove = 5, xLargeAndAbove = 6),
        )
        assertThat(carousel.peekNextPercent).isEqualTo(0.25f)
    }

    @Test
    fun `convert builds an enriched LayoutElement component on the legacy endpoint path`() {
        val products = productTokens.map { ProductForEnrichment(token = it) }
        val batch = mockk<TileBatch>()
        every { batch.recoverProductTiles(products) } returns products.associateWith { rpc ->
            EnrichedProductTile(
                productTile = ProductTileData(product = ProductTileData.Product(token = rpc.token.id)),
                brand = null,
                quickAddProductTile = null,
            )
        }

        val data = BrandPageBuyFromSamplesUpdatedData(
            recommenderClassName = "BrandPageBuyFromSamplesSduiRecommender",
            onClickEventName = "brand_page_buy_from_samples",
            recoveryKeys = products,
            carouselType = LayoutElement.Type.HIGHLIGHTED_PRODUCTS_CAROUSEL,
        )
        val context = compilerContext(session = retailerSession())
            .setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, data, batch).single()

        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.type).isEqualTo(LayoutElement.Type.HIGHLIGHTED_PRODUCTS_CAROUSEL)
        assertThat(layoutElement.placement).isEqualTo(LayoutElement.Placement.TOP)
        assertThat(layoutElement.displayPage).isEqualTo(BRAND_PAGE)
        assertThat(layoutElement.mainText).isEqualTo("Products you recently sampled")
        assertThat(layoutElement.onClickEventName).isEqualTo("brand_page_buy_from_samples")
        assertThat(layoutElement.recommenderClassName).isEqualTo("BrandPageBuyFromSamplesSduiRecommender")
        assertThat(layoutElement.tokens).containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(layoutElement.layoutElementData.map { it.leanProductTile!!.product!!.token })
            .containsExactlyElementsOf(productTokens.map { it.id })
    }

    @Test
    fun `convert grafts lean-tile fields onto quick-add tiles for BUY_FROM_SAMPLES_CAROUSEL on the legacy endpoint path`() {
        val products = productTokens.map { ProductForEnrichment(token = it) }
        val batch = mockk<TileBatch>()
        every { batch.recoverProductTiles(products) } returns products.associateWith { rpc ->
            EnrichedProductTile(
                productTile = ProductTileData(
                    product = ProductTileData.Product(token = rpc.token.id),
                    expectedShippingDate = "2026-08-01",
                    isHighlightedProductForPromotionalEvent = true,
                ),
                brand = null,
                quickAddProductTile = QuickAddProductTile(
                    product = QuickAddProductTile.QuickAddProduct(token = rpc.token.id),
                ),
            )
        }

        val data = BrandPageBuyFromSamplesUpdatedData(
            recommenderClassName = "BrandPageBuyFromSamplesSduiRecommender",
            onClickEventName = "brand_page_buy_from_samples",
            recoveryKeys = products,
            carouselType = LayoutElement.Type.BUY_FROM_SAMPLES_CAROUSEL,
        )
        val context = compilerContext(session = retailerSession())
            .setConvertToLegacyLayoutElementComponents(true)

        val layoutElement = recommender.convert(context, data, batch).single().layoutElement!!

        assertThat(layoutElement.type).isEqualTo(LayoutElement.Type.BUY_FROM_SAMPLES_CAROUSEL)
        assertThat(layoutElement.layoutElementData.map { it.quickAddProductTile!!.product!!.token })
            .containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(layoutElement.layoutElementData.map { it.quickAddProductTile!!.expectedShippingDate })
            .containsOnly("2026-08-01")
        assertThat(
            layoutElement.layoutElementData.map { it.quickAddProductTile!!.product!!.isHighlightedProductForPromotionalEvent },
        ).containsOnly(true)
    }

    @Test
    fun `convert omits layoutElementData but keeps tokens when the batch has no tiles on the legacy endpoint path`() {
        val products = productTokens.map { ProductForEnrichment(token = it) }
        val data = BrandPageBuyFromSamplesUpdatedData(
            recommenderClassName = "BrandPageBuyFromSamplesSduiRecommender",
            onClickEventName = "brand_page_buy_from_samples",
            recoveryKeys = products,
            carouselType = LayoutElement.Type.HIGHLIGHTED_PRODUCTS_CAROUSEL,
        )
        val context = compilerContext(session = retailerSession())
            .setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, data, TileBatch.EMPTY).single()

        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.tokens).containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(layoutElement.layoutElementData).isEmpty()
    }

    @Test
    fun `convert never consults the renderable gate on the legacy endpoint path`() {
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(any(), any())
        } throws AssertionError("the renderable gate must not be consulted on the legacy endpoint path")

        val products = productTokens.map { ProductForEnrichment(token = it) }
        val batch = mockk<TileBatch>()
        every { batch.recoverProductTiles(products) } returns products.associateWith { rpc ->
            EnrichedProductTile(
                productTile = ProductTileData(product = ProductTileData.Product(token = rpc.token.id)),
                brand = null,
                quickAddProductTile = null,
            )
        }
        val data = BrandPageBuyFromSamplesUpdatedData(
            recommenderClassName = "BrandPageBuyFromSamplesSduiRecommender",
            onClickEventName = "brand_page_buy_from_samples",
            recoveryKeys = products,
            carouselType = LayoutElement.Type.HIGHLIGHTED_PRODUCTS_CAROUSEL,
        )
        val context = compilerContext(session = retailerSession())
            .setConvertToLegacyLayoutElementComponents(true)

        val layoutElement = recommender.convert(context, data, batch).single().layoutElement!!

        assertThat(layoutElement.layoutElementData.map { it.leanProductTile!!.product!!.token })
            .containsExactlyElementsOf(productTokens.map { it.id })
    }

    private fun convertCarousel(
        carouselsToReturn: BrandPageLayoutRequest.CarouselsToReturn = NOT_BOTTOM_CAROUSELS,
        platform: LayoutElement.Platform = LayoutElement.Platform.WEB,
    ): Component {
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.productPage(any(), any()) } returns HttpUrl.Builder().scheme("https").host("faire.com").build()

        val products = productTokens.map { ProductForEnrichment(token = it, impressionId = "imp-${it.id}") }
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns products.associateWith { rpc ->
            EnrichedProductTile(
                productTile = ProductTileData(product = ProductTileData.Product(token = rpc.token.id)),
                brand = null,
                quickAddProductTile = null,
            )
        }

        val data = BrandPageBuyFromSamplesUpdatedData(
            recommenderClassName = "BrandPageBuyFromSamplesSduiRecommender",
            onClickEventName = "brand_page_buy_from_samples",
            recoveryKeys = products,
        )

        val context = compilerContext(session = retailerSession(), carouselsToReturn = carouselsToReturn)
            .setPlatform(platform)
        return recommender.convert(context, data, batch).single()
    }

    private fun stubSlateCarouselSetting(enabled: Boolean) {
        every { settings.get(builderRetailerSession, SDUI_SLATE_CAROUSEL_261006) } returns enabled
    }

    private fun enableRenderableTile() {
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
            )
        } returns renderableTileAdaptor
    }

    private fun retailerSession(): RetailerSessionData {
        val session = mockk<RetailerSessionData>(relaxed = true)
        every { session.retailerToken } returns retailerToken
        return session
    }

    private fun compilerContext(
        session: SessionData,
        carouselsToReturn: BrandPageLayoutRequest.CarouselsToReturn = NOT_BOTTOM_CAROUSELS,
    ): UnimplementedLayoutCompilerContext {
        val contextRetailerToken = this.retailerToken
        val contextBrandToken = this.brandToken
        return object : UnimplementedLayoutCompilerContext() {
            override val retailerTokenOptional: Token<RETAILER>? = contextRetailerToken
            override val sessionData: SessionData = session
        }.apply {
            setRequestId("test-request")
            setRequest(
                BrandPageLayoutRequest(
                    carouselsToReturn = carouselsToReturn,
                ),
            )
            setDisplayPage(BRAND_PAGE)
            setIdentifier(contextBrandToken.id)
        }
    }
}
