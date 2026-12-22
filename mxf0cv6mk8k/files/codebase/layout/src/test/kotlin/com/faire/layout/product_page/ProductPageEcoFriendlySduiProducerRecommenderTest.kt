package com.faire.layout.product_page

import com.faire.common.Token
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
import com.faire.layout.OnClickEventNames.ECO_FRIENDLY_PRODUCT_PAGE_CAROUSEL_ON_CLICK_EVENT_SUFFIX
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.carouselProductTokens
import com.faire.layout.productToken
import com.faire.layout.product_page.ProductPageEcoFriendlyRecommendationService.Companion.CAROUSEL_TITLE_STRING_KEY
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorContext
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommendationSubtitle
import com.faire.layout.recommendations.sdui.RecommendationSubtitleResolver
import com.faire.layout.recommendations.sdui.RecommenderCarouselCtaButtonResolver
import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder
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
import com.faire.proto.data.CarouselStyle.NavigationControl
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage.PRODUCT_PAGE
import com.faire.proto.data.LayoutElement.Placement.BOTTOM
import com.faire.proto.data.LayoutElement.Type.PRODUCT_TILE_CAROUSEL
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Spacing
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileBrandInfoSection
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import com.faire.settings.Settings
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private const val PLATFORM_ID = "web"
private const val COMPONENT_NAME = "$PLATFORM_ID$ECO_FRIENDLY_PRODUCT_PAGE_CAROUSEL_ON_CLICK_EVENT_SUFFIX"
private const val CAROUSEL_TITLE = "Eco-friendly products you may like"
private const val EXPLAINED_TITLE = "Products tagged eco-friendly"
private val ASSIGN_ACTION = Action(assignSetting = AssignSettingAction(settingName = "PDP_REC_SUBTITLES_261105"))
private const val SHOP_ALL_TEXT = "Shop all"
private const val CTA_LINK = "https://www.faire.com/category/Women/subcategory/Apparel/ecofriendly"
private const val RETAILER_ORDER_ANCHOR_MILLIS = 1_000L

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageEcoFriendlySduiProducerRecommenderTest {
    @get:Rule val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val settings = mockk<Settings>()
    private val stringTranslator = mockk<StringTranslator>()
    private val ecoFriendlyRecommendationService = mockk<ProductPageEcoFriendlyRecommendationService>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>()
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>()
    private val genericServerDrivenLayoutConverter = mockk<GenericServerDrivenLayoutConverter>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val renderableTileAdaptor = mockk<LoggedInRenderableProductTileAdaptor>()
    private val recommendationSubtitleResolver = mockk<RecommendationSubtitleResolver> {
        every { resolve(any(), any()) } returns RecommendationSubtitle(text = null, onView = listOf())
    }
    private var resolvedAdaptor: LoggedInRenderableProductTileAdaptor? = null
    private var renderableGateReads = 0
    private var retrievals = 0

    private var buyModeTreatment: BuyModePdpTreatment = BuyModePdpTreatment.Ineligible

    private val recommender = ProductPageEcoFriendlySduiProducerRecommender(
        stringTranslator = stringTranslator,
        ecoFriendlyRecommendationService = ecoFriendlyRecommendationService,
        productCarouselBuilder = testRecommenderProductCarouselBuilder(
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = requestInformationProvider,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = sduiNavigationLinkResolver,
            ),
        ),
        carouselCtaButtonResolver = RecommenderCarouselCtaButtonResolver(
            urlFactoryBuilderProvider = urlFactoryBuilderProvider,
            navigationResolver = sduiNavigationLinkResolver,
        ),
        genericServerDrivenLayoutConverter = genericServerDrivenLayoutConverter,
        renderableTileAdaptorResolver = renderableTileAdaptorResolver,
        carouselTileParityResolver = ProductPageCarouselTileParityResolver(settings),
        recommendationSubtitleResolver = recommendationSubtitleResolver,

    )

    private val retailerToken = Token.generate<RETAILER>()
    private val currentProductToken = Token.generate<PRODUCT>()
    private val productTokens = List(3) { Token.generate<PRODUCT>() }
    private val brand = LeanProductTile.Brand(token = "b_123", name = "Test Brand")

    init {
        buyModeTreatment = BuyModePdpTreatment.Ineligible
        every { requestInformationProvider.getIfInScope() } returns null
        every { stringTranslator.get(CAROUSEL_TITLE_STRING_KEY) } returns CAROUSEL_TITLE
        every { stringTranslator.get("layout.server_driven_ui.shop_all") } returns SHOP_ALL_TEXT
        every { settings.get(any<RetailerSessionData>(), PDP_CAROUSEL_TILE_PARITY_XP_261022) } returns false
        every { genericServerDrivenLayoutConverter.createLayoutElementConversionInput(any(), any()) } answers {
            LayoutElementConversionInput(layoutElement = firstArg())
        }
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
            )
        } answers {
            renderableGateReads++
            resolvedAdaptor
        }
        every { renderableTileAdaptor.adapt(any(), any()) } answers {
            RenderableProductTile(
                metadata = RenderableProductTileMetadata(productToken = firstArg<ProductTileData>().product?.token),
                brandInfo = RenderableProductTileBrandInfoSection(
                    brandToken = secondArg<RenderableProductTileAdaptorContext>().brand?.token,
                ),
            )
        }
        every { sduiNavigationLinkResolver.resolveLink(any()) } answers { firstArg<HttpUrl>().toString() }

        val urlFactoryBuilder = mockk<UrlFactory.Builder>()
        val urlFactory = mockk<UrlFactory>()
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.productPage(any(), any()) } returns
            HttpUrl.Builder().scheme("https").host("faire.com").build()
        every { urlFactory.tryParseAbsoluteUrl(CTA_LINK) } returns CTA_LINK.toHttpUrl()
    }

    @Test
    fun `missing treatment retains legacy carousel data without exposure`() {
        stubCarousel()
        val data = recommender.produces(compilerContext(), buyModeTreatment = null) as ProductPageEcoFriendlySduiData
        val component = recommender.convert(compilerContext(), data, batchRecovering(data.recoveryKeys)).single()
        assertThat(data.buyModeTreatment).isEqualTo(BuyModePdpTreatment.Ineligible)
        assertThat(component.onView).isEmpty()
    }

    @Test
    fun `new-to-brand control retains carousel data`() {
        buyModeTreatment = BuyModePdpTreatment.Control(BuyModeJourney.NewToBrand)
        stubCarousel()

        assertThat(recommender.produces(compilerContext(), buyModeTreatment = buyModeTreatment)).isNotNull()
    }

    @Test
    fun `returning control retains carousel data`() {
        buyModeTreatment = BuyModePdpTreatment.Control(
            BuyModeJourney.Returning(RETAILER_ORDER_ANCHOR_MILLIS.toDateTime()),
        )
        stubCarousel()

        assertThat(recommender.produces(compilerContext(), buyModeTreatment = buyModeTreatment)).isNotNull()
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
        val products = sampleProducts()
        val context = compilerContext().setConvertToLegacyLayoutElementComponents(true)
        val component = recommender.convert(context, carouselData(products), batchRecovering(products, brand)).single()
        assertThat(component.layoutElement!!.layoutElementDataAssignSettingsOnClientView).isEmpty()
    }

    @Test
    fun `control renders the carousel with Buy Mode assignment on view`() {
        buyModeTreatment = BuyModePdpTreatment.Control(BuyModeJourney.NewToBrand)
        val products = sampleProducts()

        val component = recommender.convert(compilerContext(), carouselData(products), batchRecovering(products)).single()

        BuyModePdpExposureAssertions.assertAssignedOnView(component)
    }

    @Test
    fun `unknown treatment retains carousel data without assignment on view`() {
        buyModeTreatment = BuyModePdpTreatment.Treatment(
            BuyModeJourney.Unknown(BuyModeJourneyUnknownReason.LOOKUP_FAILED),
        )
        stubCarousel()
        val products = sampleProducts()

        assertThat(recommender.produces(compilerContext(), buyModeTreatment = buyModeTreatment)).isNotNull()
        val component = recommender.convert(compilerContext(), carouselData(products), batchRecovering(products)).single()

        assertThat(component.onView).isEmpty()
    }

    @Test
    fun `known new-to-brand treatment suppresses before recommendation retrieval`() {
        buyModeTreatment = BuyModePdpTreatment.Treatment(BuyModeJourney.NewToBrand)
        stubCarousel()

        assertThat(recommender.produces(compilerContext(), buyModeTreatment = buyModeTreatment)).isNull()
        assertThat(retrievals).isEqualTo(0)
    }

    @Test
    fun `known returning treatment suppresses before recommendation retrieval`() {
        buyModeTreatment = BuyModePdpTreatment.Treatment(
            BuyModeJourney.Returning(RETAILER_ORDER_ANCHOR_MILLIS.toDateTime()),
        )
        stubCarousel()

        assertThat(recommender.produces(compilerContext(), buyModeTreatment = buyModeTreatment)).isNull()
        assertThat(retrievals).isEqualTo(0)
    }

    @Test
    fun `produces returns null for a logged out session`() {
        assertThat(recommender.produces(compilerContext(session = retailerSession(isLoggedOut = true)), buyModeTreatment = buyModeTreatment)).isNull()
    }

    @Test
    fun `produces returns null when session data is not a retailer session`() {
        val session = mockk<SessionData>(relaxed = true)
        every { session.retailerToken } returns null

        assertThat(recommender.produces(compilerContext(session = session), buyModeTreatment = buyModeTreatment)).isNull()
    }

    @Test
    fun `produces returns null when the product page has no identifier`() {
        stubCarousel()

        assertThat(recommender.produces(compilerContext(identifier = null), buyModeTreatment = buyModeTreatment)).isNull()
    }

    @Test
    fun `produces returns null when the shared service resolves no carousel`() {
        every {
            ecoFriendlyRecommendationService.resolveCarousel(
                retailerToken = retailerToken,
                productToken = currentProductToken,
                platformId = PLATFORM_ID,
            )
        } returns null

        assertThat(recommender.produces(compilerContext(), buyModeTreatment = buyModeTreatment)).isNull()
    }

    @Test
    fun `produces carries the platform-prefixed event name, cta link and ranked recovery keys`() {
        stubCarousel()

        val data = recommender.produces(compilerContext(), buyModeTreatment = buyModeTreatment) as ProductPageEcoFriendlySduiData

        assertThat(data.recommenderClassName).isEqualTo("ProductPageEcoFriendlySduiProducerRecommender")
        assertThat(data.onClickEventName).isEqualTo(COMPONENT_NAME)
        assertThat(data.ctaLink).isEqualTo(CTA_LINK)
        assertThat(data.type).isEqualTo(ComponentType.PRODUCT_TILE_CAROUSEL)
        assertThat(data.placement).isEqualTo(BOTTOM)
        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(productTokens)
    }

    @Test
    fun `convert returns empty when no tiles can be recovered from the batch`() {
        val components = recommender.convert(compilerContext(), carouselData(sampleProducts()), TileBatch.EMPTY)

        assertThat(components).isEmpty()
    }

    @Test
    fun `convert wraps recovered tiles in a CarouselComponent with the product-page chrome on web`() {
        val products = sampleProducts()

        val component = recommender.convert(
            compilerContext(),
            carouselData(products),
            batchRecovering(products, brand = brand),
        ).single()

        val carousel = component.carouselComponent!!
        assertThat(carousel.title?.text).isEqualTo(CAROUSEL_TITLE)
        assertThat(component.loggingData?.componentName).isEqualTo(COMPONENT_NAME)
        assertThat(component.carouselProductTokens()).containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(carousel.style?.navigationControl).isEqualTo(NavigationControl.DEFAULT_PRIMARY_NAVIGATION_CONTROL)
        with(carousel.style?.tileWidth?.fractional?.responsiveTilesPerSlide!!) {
            assertThat(mobileAndAbove).isEqualTo(2.25f)
            assertThat(tabletAndAbove).isEqualTo(4.25f)
            assertThat(desktopAndAbove).isEqualTo(5f)
            assertThat(xLargeAndAbove).isNull()
        }
        assertThat(component.style?.responsiveHorizontalSpacing?.tabletAndAbove).isEqualTo(Spacing.R)
        assertThat(component.style?.responsiveHorizontalSpacing?.desktopAndAbove).isEqualTo(Spacing.SPACING_NONE)
        // Desktop web has no CTA text, so the legacy converter rendered no header CTA and no trailing tile.
        assertThat(carousel.ctaButton).isNull()
        assertThat(carousel.tiles).noneMatch { it.buttonTile != null }
        assertThat(carousel.subTitle).isNull()
        assertThat(component.onView).isEmpty()
    }

    @Test
    fun `convert uses the explained title and assigns the experiment on view in treatment`() {
        every { stringTranslator.get("layout.api.product.similar-eco-friendly.title.explained") } returns EXPLAINED_TITLE
        every { recommendationSubtitleResolver.resolve(any(), any()) } answers {
            secondArg<() -> String?>().invoke()
            RecommendationSubtitle(text = EXPLAINED_TITLE, onView = listOf(ASSIGN_ACTION))
        }
        val products = sampleProducts()

        val component = recommender.convert(
            compilerContext(),
            carouselData(products),
            batchRecovering(products, brand = brand),
        ).single()

        assertThat(component.carouselComponent!!.title?.text).isEqualTo(EXPLAINED_TITLE)
        assertThat(component.carouselComponent!!.subTitle).isNull()
        assertThat(component.onView).containsExactly(ASSIGN_ACTION)
    }

    @Test
    fun `convert shows six xLarge tiles per slide in the carousel tile parity treatment`() {
        every { settings.get(any<RetailerSessionData>(), PDP_CAROUSEL_TILE_PARITY_XP_261022) } returns true
        val products = sampleProducts()

        val component = recommender.convert(
            compilerContext(),
            carouselData(products),
            batchRecovering(products, brand = brand),
        ).single()

        assertThat(component.carouselComponent!!.style?.tileWidth?.fractional?.responsiveTilesPerSlide?.xLargeAndAbove)
            .isEqualTo(6f)
    }

    @Test
    fun `convert renders an arrow cta without a trailing tile on the mobile app`() {
        val products = sampleProducts()

        val component = recommender.convert(
            compilerContext(platform = LayoutElement.Platform.APP, isMobileApp = true),
            carouselData(products),
            batchRecovering(products, brand = brand),
        ).single()

        val carousel = component.carouselComponent!!
        assertThat(carousel.style?.tileWidth)
            .isEqualTo(RecommenderProductCarouselBuilder.STANDARD_PRODUCT_CAROUSEL_STYLE.tileWidth)
        assertThat(component.style?.responsiveHorizontalSpacing?.mobileAndAbove).isEqualTo(Spacing.SPACING_NONE)
        with(carousel.ctaButton!!) {
            assertThat(icon?.type).isEqualTo(FaireIcon.Type.ARROW)
            assertThat(text).isNull()
            assertThat(onClick.single().navigate?.link).isEqualTo(CTA_LINK)
        }
        assertThat(carousel.tiles).hasSize(productTokens.size)
        assertThat(carousel.tiles.map { it.productToken() })
            .containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(carousel.tiles).noneMatch { it.buttonTile != null }
    }

    @Test
    fun `convert renders the arrow cta without a trailing tile on mobile web`() {
        val products = sampleProducts()

        val carousel = recommender.convert(
            compilerContext(isWebMobile = true),
            carouselData(products),
            batchRecovering(products, brand = brand),
        ).single().carouselComponent!!

        assertThat(carousel.ctaButton!!.onClick.single().navigate?.link).isEqualTo(CTA_LINK)
        assertThat(carousel.tiles).hasSize(productTokens.size)
        assertThat(carousel.tiles).noneMatch { it.buttonTile != null }
    }

    @Test
    fun `convert preserves recovery-key order regardless of recovered-map iteration order`() {
        val products = sampleProducts()
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns
            enrichedTiles(products, brand).entries.reversed().associate { it.key to it.value }

        val component = recommender.convert(compilerContext(), carouselData(products), batch).single()

        assertThat(component.carouselProductTokens()).containsExactlyElementsOf(productTokens.map { it.id })
    }

    @Test
    fun `convert keeps legacy tiles carrying per-tile brand info when the renderable gate is off`() {
        val products = sampleProducts()

        val carousel = recommender.convert(
            compilerContext(),
            carouselData(products),
            batchRecovering(products, brand = brand),
        ).single().carouselComponent!!

        assertThat(carousel.tiles).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNull()
            assertThat(tile.productWithBrandInfoTile!!.brand!!.token).isEqualTo(brand.token)
        }
    }

    @Test
    fun `convert emits renderable tiles when the renderable gate is on`() {
        resolvedAdaptor = renderableTileAdaptor
        val products = sampleProducts()

        val carousel = recommender.convert(
            compilerContext(),
            carouselData(products),
            batchRecovering(products, brand = brand),
        ).single().carouselComponent!!

        assertThat(carousel.tiles.map { it.renderableProductTile!!.metadata!!.productToken })
            .containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(carousel.tiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.renderableProductTile!!.brandInfo!!.brandToken).isEqualTo(brand.token)
        }
    }

    @Test
    fun `convert keeps the carousel chrome when the renderable gate is on`() {
        val products = sampleProducts()
        val legacyComponent = recommender.convert(
            compilerContext(),
            carouselData(products),
            batchRecovering(products, brand = brand),
        ).single()

        resolvedAdaptor = renderableTileAdaptor
        val renderableComponent = recommender.convert(
            compilerContext(),
            carouselData(products),
            batchRecovering(products, brand = brand),
        ).single()

        assertThat(renderableComponent.carouselComponent!!.title).isEqualTo(legacyComponent.carouselComponent!!.title)
        assertThat(renderableComponent.carouselComponent!!.style).isEqualTo(legacyComponent.carouselComponent!!.style)
        assertThat(renderableComponent.style).isEqualTo(legacyComponent.style)
        assertThat(renderableComponent.loggingData).isEqualTo(legacyComponent.loggingData)
    }

    @Test
    fun `convert builds an enriched LayoutElement component on the legacy endpoint path`() {
        val products = sampleProducts()
        val context = compilerContext().setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(
            context,
            carouselData(products),
            batchRecovering(products, brand = brand),
        ).single()

        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.type).isEqualTo(PRODUCT_TILE_CAROUSEL)
        assertThat(layoutElement.placement).isEqualTo(BOTTOM)
        assertThat(layoutElement.displayPage).isEqualTo(PRODUCT_PAGE)
        assertThat(layoutElement.mainText).isEqualTo(CAROUSEL_TITLE)
        assertThat(layoutElement.onClickEventName).isEqualTo(COMPONENT_NAME)
        assertThat(layoutElement.ctaLink).isEqualTo(CTA_LINK)
        assertThat(layoutElement.tokens).containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(layoutElement.rpcProducts).containsExactlyElementsOf(products.map { it.toProto() })
        assertThat(layoutElement.layoutElementData.map { it.leanProductWithBrandTile!!.product!!.product!!.token })
            .containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(layoutElement.layoutElementData.map { it.leanProductWithBrandTile!!.brand }).containsOnly(brand)
    }

    @Test
    fun `convert stays on the legacy LayoutElement path without reading the renderable gate`() {
        resolvedAdaptor = renderableTileAdaptor
        val products = sampleProducts()
        val context = compilerContext().setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(
            context,
            carouselData(products),
            batchRecovering(products, brand = brand),
        ).single()

        assertThat(component.carouselComponent).isNull()
        assertThat(component.layoutElement).isNotNull()
        assertThat(renderableGateReads).isEqualTo(0)
    }

    @Test
    fun `convert omits layoutElementData but keeps tokens when the batch has no tiles on the legacy endpoint path`() {
        val products = sampleProducts()
        val context = compilerContext().setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, carouselData(products), TileBatch.EMPTY).single()

        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.tokens).containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(layoutElement.layoutElementData).isEmpty()
    }

    private fun assertLegacyBuyModeAssignment() {
        val products = sampleProducts()
        val context = compilerContext().setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, carouselData(products), batchRecovering(products, brand)).single()

        BuyModePdpExposureAssertions.assertLegacyAssignedOnView(component)
    }

    private fun stubCarousel() {
        every {
            ecoFriendlyRecommendationService.resolveCarousel(
                retailerToken = retailerToken,
                productToken = currentProductToken,
                platformId = PLATFORM_ID,
            )
        } answers {
            retrievals++
            ProductPageEcoFriendlyRecommendationService.Carousel(
                productTokens = productTokens,
                onClickEventName = COMPONENT_NAME,
                ctaLink = CTA_LINK,
            )
        }
    }

    private fun sampleProducts(): List<ProductForEnrichment> =
        productTokens.map { ProductForEnrichment(token = it, impressionId = "imp-${it.id}") }

    private fun carouselData(recoveryKeys: List<ProductForEnrichment>): ProductPageEcoFriendlySduiData =
        ProductPageEcoFriendlySduiData(
            buyModeTreatment = buyModeTreatment,
            recommenderClassName = "ProductPageEcoFriendlySduiProducerRecommender",
            onClickEventName = COMPONENT_NAME,
            ctaLink = CTA_LINK,
            recoveryKeys = recoveryKeys,
        )

    private fun batchRecovering(
        products: List<ProductForEnrichment>,
        brand: LeanProductTile.Brand? = null,
    ): TileBatch {
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns enrichedTiles(products, brand)
        return batch
    }

    private fun enrichedTiles(
        products: List<ProductForEnrichment>,
        brand: LeanProductTile.Brand?,
    ): Map<ProductForEnrichment, EnrichedProductTile> = products.associateWith { product ->
        EnrichedProductTile(
            productTile = ProductTileData(
                product = ProductTileData.Product(token = product.token.id, brandToken = brand?.token),
            ),
            brand = brand,
            quickAddProductTile = null,
        )
    }

    private fun compilerContext(
        session: SessionData = retailerSession(),
        identifier: String? = currentProductToken.id,
        platform: LayoutElement.Platform = LayoutElement.Platform.WEB,
        isMobileApp: Boolean = false,
        isWebMobile: Boolean = false,
    ): UnimplementedLayoutCompilerContext {
        val requestInformation = mockk<RequestInformation>()
        every { requestInformation.platformId } returns PLATFORM_ID
        every { requestInformation.isMobileApp } returns isMobileApp
        every { requestInformation.isWebMobile } returns isWebMobile

        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val requestInformation: RequestInformation = requestInformation
        }.apply {
            setRequestId("test-request")
            setDisplayPage(PRODUCT_PAGE)
            setPlatform(platform)
            identifier?.let { setIdentifier(it) }
        }
    }

    private fun retailerSession(isLoggedOut: Boolean = false): RetailerSessionData {
        val session = mockk<RetailerSessionData>(relaxed = true)
        every { session.retailerToken } returns retailerToken
        every { session.isLoggedOut } returns isLoggedOut
        return session
    }
}
