package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.OnClickEventNames.PDP_SHOP_BY_ATTRIBUTES
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.carouselProductTokens
import com.faire.layout.productToken
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorContext
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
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
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage.PRODUCT_PAGE
import com.faire.proto.data.LayoutElement.Placement.BOTTOM
import com.faire.proto.data.LayoutElement.Type.PRODUCT_TILE_CAROUSEL
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Spacing
import com.faire.proto.layout.LayoutRetailer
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
private const val COMPONENT_NAME = "$PLATFORM_ID$PDP_SHOP_BY_ATTRIBUTES"
private const val CAROUSEL_TITLE = "More missy styles"
private const val CTA_TEXT = "Shop Jeans"
private const val CTA_PATH = "/category/Women/subcategory/Apparel/Jeans?filters=product_attribute%3Ata-fit%3Atv-fit-missy"
private const val CTA_URL = "https://www.faire.com$CTA_PATH"
private const val SHOP_ALL_TEXT = "Shop all"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageWomensApparelAttributesSduiProducerRecommenderTest {
    @get:Rule val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val settings = mockk<Settings>()
    private val stringTranslator = mockk<StringTranslator>()
    private val womensApparelAttributesRecommendationService =
        mockk<ProductPageWomensApparelAttributesRecommendationService>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>()
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>()
    private val genericServerDrivenLayoutConverter = mockk<GenericServerDrivenLayoutConverter>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val renderableTileAdaptor = mockk<LoggedInRenderableProductTileAdaptor>()
    private var resolvedAdaptor: LoggedInRenderableProductTileAdaptor? = null
    private var renderableGateReads = 0

    private val recommender = ProductPageWomensApparelAttributesSduiProducerRecommender(
        stringTranslator = stringTranslator,
        womensApparelAttributesRecommendationService = womensApparelAttributesRecommendationService,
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
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val currentProductToken = Token.generate<PRODUCT>()
    private val productTokens = List(3) { Token.generate<PRODUCT>() }
    private val brand = LeanProductTile.Brand(token = "b_123", name = "Test Brand")

    init {
        every { requestInformationProvider.getIfInScope() } returns null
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
        every { urlFactory.ctaLinkedPage(CTA_PATH) } returns CTA_URL.toHttpUrl()
        every { urlFactory.tryParseAbsoluteUrl(CTA_URL) } returns CTA_URL.toHttpUrl()
    }

    @Test
    fun `produces returns null for a logged out session`() {
        assertThat(recommender.produces(compilerContext(session = retailerSession(isLoggedOut = true)))).isNull()
    }

    @Test
    fun `produces returns null when session data is not a retailer session`() {
        val session = mockk<SessionData>(relaxed = true)
        every { session.retailerToken } returns null

        assertThat(recommender.produces(compilerContext(session = session))).isNull()
    }

    @Test
    fun `produces returns null when the product page has no identifier`() {
        stubCarousel()

        assertThat(recommender.produces(compilerContext(identifier = null))).isNull()
    }

    @Test
    fun `produces returns null when the context has no retailer`() {
        stubCarousel()

        assertThat(recommender.produces(compilerContext(layoutRetailer = null))).isNull()
    }

    @Test
    fun `produces returns null when the shared service resolves no carousel`() {
        every {
            womensApparelAttributesRecommendationService.resolveCarousel(
                retailerToken = retailerToken,
                productToken = currentProductToken,
                platformId = PLATFORM_ID,
                isMobileApp = false,
            )
        } returns null

        assertThat(recommender.produces(compilerContext())).isNull()
    }

    @Test
    fun `produces carries the resolved copy, links and ranked recovery keys with vertical imagery`() {
        stubCarousel()

        val data = recommender.produces(compilerContext()) as ProductPageWomensApparelAttributesSduiData

        assertThat(data.recommenderClassName).isEqualTo("ProductPageWomensApparelAttributesSduiProducerRecommender")
        assertThat(data.onClickEventName).isEqualTo(COMPONENT_NAME)
        assertThat(data.mainText).isEqualTo(CAROUSEL_TITLE)
        assertThat(data.ctaText).isEqualTo(CTA_TEXT)
        assertThat(data.ctaLink).isEqualTo(CTA_PATH)
        assertThat(data.type).isEqualTo(ComponentType.PRODUCT_TILE_CAROUSEL)
        assertThat(data.placement).isEqualTo(BOTTOM)
        assertThat(data.showVerticalImagery).isTrue()
        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(productTokens)
    }

    @Test
    fun `convert returns empty when no tiles can be recovered from the batch`() {
        val components = recommender.convert(compilerContext(), carouselData(sampleProducts()), TileBatch.EMPTY)

        assertThat(components).isEmpty()
    }

    @Test
    fun `convert renders a text cta resolved from the site-relative link on web`() {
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
        assertThat(carousel.style?.tileWidth?.fractional?.responsiveTilesPerSlide?.xLargeAndAbove).isNull()
        assertThat(component.style?.responsiveHorizontalSpacing?.tabletAndAbove).isEqualTo(Spacing.R)
        assertThat(component.style?.responsiveHorizontalSpacing?.desktopAndAbove).isEqualTo(Spacing.SPACING_NONE)
        with(carousel.ctaButton!!) {
            assertThat(text).isEqualTo(CTA_TEXT)
            assertThat(icon).isNull()
            assertThat(onClick.single().navigate?.link).isEqualTo(CTA_URL)
        }
        assertThat(carousel.tiles).noneMatch { it.buttonTile != null }
        assertThat(component.onView).isEmpty()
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
            carouselData(products, ctaText = null, ctaLink = CTA_URL),
            batchRecovering(products, brand = brand),
        ).single()

        val carousel = component.carouselComponent!!
        assertThat(carousel.style?.tileWidth)
            .isEqualTo(RecommenderProductCarouselBuilder.STANDARD_PRODUCT_CAROUSEL_STYLE.tileWidth)
        assertThat(component.style?.responsiveHorizontalSpacing?.mobileAndAbove).isEqualTo(Spacing.SPACING_NONE)
        with(carousel.ctaButton!!) {
            assertThat(icon?.type).isEqualTo(FaireIcon.Type.ARROW)
            assertThat(text).isNull()
            assertThat(onClick.single().navigate?.link).isEqualTo(CTA_URL)
        }
        assertThat(carousel.tiles).hasSize(productTokens.size)
        assertThat(carousel.tiles.map { it.productToken() })
            .containsExactlyElementsOf(productTokens.map { it.id })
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
    fun `convert builds an enriched LayoutElement component on the legacy endpoint path`() {
        resolvedAdaptor = renderableTileAdaptor
        val products = sampleProducts()
        val context = compilerContext().setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(
            context,
            carouselData(products),
            batchRecovering(products, brand = brand),
        ).single()

        assertThat(component.carouselComponent).isNull()
        assertThat(renderableGateReads).isEqualTo(0)
        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.type).isEqualTo(PRODUCT_TILE_CAROUSEL)
        assertThat(layoutElement.placement).isEqualTo(BOTTOM)
        assertThat(layoutElement.displayPage).isEqualTo(PRODUCT_PAGE)
        assertThat(layoutElement.showVerticalImagery).isTrue()
        assertThat(layoutElement.mainText).isEqualTo(CAROUSEL_TITLE)
        assertThat(layoutElement.onClickEventName).isEqualTo(COMPONENT_NAME)
        assertThat(layoutElement.ctaText).isEqualTo(CTA_TEXT)
        assertThat(layoutElement.ctaLink).isEqualTo(CTA_PATH)
        assertThat(layoutElement.tokens).containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(layoutElement.rpcProducts).containsExactlyElementsOf(products.map { it.toProto() })
        assertThat(layoutElement.layoutElementData.map { it.leanProductWithBrandTile!!.product!!.product!!.token })
            .containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(layoutElement.layoutElementData.map { it.leanProductWithBrandTile!!.brand }).containsOnly(brand)
    }

    private fun stubCarousel() {
        every {
            womensApparelAttributesRecommendationService.resolveCarousel(
                retailerToken = retailerToken,
                productToken = currentProductToken,
                platformId = PLATFORM_ID,
                isMobileApp = false,
            )
        } returns ProductPageWomensApparelAttributesRecommendationService.Carousel(
            mainText = CAROUSEL_TITLE,
            onClickEventName = COMPONENT_NAME,
            ctaText = CTA_TEXT,
            ctaLink = CTA_PATH,
            productTokens = productTokens,
        )
    }

    private fun sampleProducts(): List<ProductForEnrichment> =
        productTokens.map { ProductForEnrichment(token = it, impressionId = "imp-${it.id}") }

    private fun carouselData(
        recoveryKeys: List<ProductForEnrichment>,
        ctaText: String? = CTA_TEXT,
        ctaLink: String = CTA_PATH,
    ): ProductPageWomensApparelAttributesSduiData =
        ProductPageWomensApparelAttributesSduiData(
            recommenderClassName = "ProductPageWomensApparelAttributesSduiProducerRecommender",
            onClickEventName = COMPONENT_NAME,
            mainText = CAROUSEL_TITLE,
            ctaText = ctaText,
            ctaLink = ctaLink,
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
        layoutRetailer: LayoutRetailer? = LayoutRetailer(token = retailerToken.id),
    ): UnimplementedLayoutCompilerContext {
        val requestInformation = mockk<RequestInformation>()
        every { requestInformation.platformId } returns PLATFORM_ID
        every { requestInformation.isMobileApp } returns isMobileApp
        every { requestInformation.isWebMobile } returns false

        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val requestInformation: RequestInformation = requestInformation
            override val retailer: LayoutRetailer? = layoutRetailer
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
