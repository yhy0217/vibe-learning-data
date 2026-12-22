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
import com.faire.layout.OnClickEventNames.INSIDER_DISCOUNT_PRODUCTS_CAROUSEL_SUFFIX
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_page.ProductPageInsiderDiscountCarouselProductsResolver.InsiderDiscountCarouselProducts
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.testRecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.pdp.ProductPageSetting.PDP_CAROUSEL_TILE_PARITY_XP_261022
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.Membership
import com.faire.proto.data.Spacing
import com.faire.proto.layout.LayoutRetailer
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import com.faire.retailers.insider.InsiderMarketingPageSetting.HIGHLIGHT_MAOO_DISCOUNTS_ENROLLED_XP_260924
import com.faire.retailers.insider.InsiderMarketingPageSetting.HIGHLIGHT_MAOO_DISCOUNTS_UNENROLLED_XP_260924
import com.faire.settings.Settings
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageInsiderDiscountSduiProducerRecommenderTest {
    @get:Rule val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val stringTranslator = mockk<StringTranslator>()
    private val insiderDiscountCarouselGate = mockk<ProductPageInsiderDiscountCarouselGate>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val settings = mockk<Settings>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val renderableTileAdaptor = mockk<LoggedInRenderableProductTileAdaptor>()
    private var resolvedAdaptor: LoggedInRenderableProductTileAdaptor? = null

    private val recommender = ProductPageInsiderDiscountSduiProducerRecommender(
        stringTranslator = stringTranslator,
        insiderDiscountCarouselGate = insiderDiscountCarouselGate,
        productCarouselBuilder = testRecommenderProductCarouselBuilder(
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = requestInformationProvider,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = sduiNavigationLinkResolver,
            ),
        ),
        requestInformationProvider = requestInformationProvider,
        carouselTileParityResolver = ProductPageCarouselTileParityResolver(settings),
        renderableTileAdaptorResolver = renderableTileAdaptorResolver,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val productToken = Token.generate<PRODUCT>()
    private val rpcProducts = List(5) { Token.generate<PRODUCT>() }
        .map { ProductForEnrichment(token = it, impressionId = "imp-${it.id}") }
    private val carouselProducts = InsiderDiscountCarouselProducts(
        recoveryKeys = rpcProducts.map { it.toProto() },
        showVerticalImagery = true,
    )

    init {
        every { stringTranslator.get(any()) } answers { firstArg() }
        every { requestInformationProvider.getIfInScope() } returns null as RequestInformation?
        every { settings.get(any<RetailerSessionData>(), PDP_CAROUSEL_TILE_PARITY_XP_261022) } returns false
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
            )
        } answers { resolvedAdaptor }
        every { renderableTileAdaptor.adapt(any(), any()) } answers {
            RenderableProductTile(
                metadata = RenderableProductTileMetadata(productToken = firstArg<ProductTileData>().product?.token),
            )
        }
    }

    @Test
    fun `produces returns null when the gate is not satisfied`() {
        every { insiderDiscountCarouselGate.evaluate(any()) } returns null

        assertThat(recommender.produces(compilerContext())).isNull()
    }

    @Test
    fun `produces returns carousel data in the treatment arm`() {
        givenGate(carouselTakesSlot = true)

        val result = recommender.produces(compilerContext()) as? ProductPageInsiderDiscountSduiUpdatedData

        assertThat(result).isNotNull()
        assertThat(result!!.onClickEventName).isEqualTo("web_$INSIDER_DISCOUNT_PRODUCTS_CAROUSEL_SUFFIX")
        assertThat(result.recoveryKeys).isEqualTo(rpcProducts)
        assertThat(result.showVerticalImagery).isTrue()
        assertThat(result.type).isEqualTo(ComponentType.PRODUCT_TILE_CAROUSEL)
    }

    @Test
    fun `produces carries the same products in control so both arms are filtered identically`() {
        givenGate(carouselTakesSlot = false)

        val result = recommender.produces(compilerContext()) as? ProductPageInsiderDiscountSduiUpdatedData

        assertThat(result).isNotNull()
        assertThat(result!!.recoveryKeys).isEqualTo(rpcProducts)
        assertThat(result.type).isEqualTo(ComponentType.NO_OP_LAYOUT_ELEMENT)
    }

    @Test
    fun `convert builds carousel with insider discount carousel title`() {
        givenRecoverableTiles()
        every { stringTranslator.get(ProductPageInsiderDiscountSduiProducerRecommender.CAROUSEL_TITLE_STRING_KEY) } returns
            "Get 5% off when you shop new brands"

        val component = recommender.convert(compilerContext(), carouselData(), batch()).single()

        assertThat(component.carouselComponent!!.title?.text)
            .isEqualTo("Get 5% off when you shop new brands")
    }

    @Test
    fun `convert builds carousel with the enrolled xp assign setting on view for an active member`() {
        givenRecoverableTiles()

        val components = recommender.convert(compilerContext(), carouselData(), batch())

        assertThat(components).hasSize(1)
        assertThat(components.single().loggingData?.componentName)
            .isEqualTo("web_$INSIDER_DISCOUNT_PRODUCTS_CAROUSEL_SUFFIX")
        assertThat(components.single().onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(HIGHLIGHT_MAOO_DISCOUNTS_ENROLLED_XP_260924.name)
        with(components.single()) {
            assertThat(style?.responsiveHorizontalSpacing?.tabletAndAbove).isEqualTo(Spacing.R)
            assertThat(style?.responsiveHorizontalSpacing?.desktopAndAbove).isEqualTo(Spacing.SPACING_NONE)
            assertThat(carouselComponent!!.style?.tileWidth?.fractional?.responsiveTilesPerSlide?.xLargeAndAbove)
                .isNull()
        }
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
    fun `convert keeps legacy tiles when the renderable gate is off`() {
        givenRecoverableTiles()

        val carousel = recommender.convert(compilerContext(), carouselData(), batch()).single().carouselComponent!!

        assertThat(carousel.tiles).hasSameSizeAs(rpcProducts)
        assertThat(carousel.tiles).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNotNull()
        }
    }

    @Test
    fun `convert emits renderable tiles when the renderable gate is on`() {
        givenRecoverableTiles()
        resolvedAdaptor = renderableTileAdaptor

        val carousel = recommender.convert(compilerContext(), carouselData(), batch()).single().carouselComponent!!

        assertThat(carousel.tiles.map { it.renderableProductTile!!.metadata!!.productToken })
            .containsExactlyElementsOf(rpcProducts.map { it.token.id })
        assertThat(carousel.tiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
        }
    }

    @Test
    fun `convert assigns the unenrolled xp on view for a retailer without an active membership`() {
        givenRecoverableTiles()

        val components = recommender.convert(
            compilerContext(latestMembershipState = Membership.State.CANCELED),
            carouselData(),
            batch(),
        )

        assertThat(components.single().onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(HIGHLIGHT_MAOO_DISCOUNTS_UNENROLLED_XP_260924.name)
    }

    @Test
    fun `convert renders nothing but still records the assignment in control`() {
        givenRecoverableTiles()

        val component = recommender.convert(compilerContext(), assignmentCarrierData(), batch()).single()

        assertThat(component.carouselComponent).isNull()
        assertThat(component.spacerComponent?.verticalSpacing).isEqualTo(Spacing.SPACING_NONE)
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(HIGHLIGHT_MAOO_DISCOUNTS_ENROLLED_XP_260924.name)
        verify(exactly = 0) { settings.get(any<RetailerSessionData>(), PDP_CAROUSEL_TILE_PARITY_XP_261022) }
    }

    @Test
    fun `convert records the unenrolled assignment in control for a retailer without a membership`() {
        givenRecoverableTiles()

        val component = recommender.convert(
            compilerContext(latestMembershipState = null),
            assignmentCarrierData(),
            batch(),
        ).single()

        assertThat(component.carouselComponent).isNull()
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(HIGHLIGHT_MAOO_DISCOUNTS_UNENROLLED_XP_260924.name)
    }

    @Test
    fun `convert records nothing in control when treatment would not have rendered a carousel`() {
        val batch = batch()
        every { batch.recoverProductTiles(rpcProducts) } returns mapOf()

        assertThat(recommender.convert(compilerContext(), assignmentCarrierData(), batch)).isEmpty()
    }

    private fun givenGate(carouselTakesSlot: Boolean) {
        every { insiderDiscountCarouselGate.evaluate(any()) } returns ProductPageInsiderDiscountCarouselGate.Result(
            products = carouselProducts,
            carouselTakesSlot = carouselTakesSlot,
        )
    }

    private fun carouselData(): ProductPageInsiderDiscountSduiUpdatedData = ProductPageInsiderDiscountSduiUpdatedData(
        recommenderClassName = "ProductPageInsiderDiscountSduiProducerRecommender",
        onClickEventName = "web_$INSIDER_DISCOUNT_PRODUCTS_CAROUSEL_SUFFIX",
        recoveryKeys = rpcProducts,
        showVerticalImagery = null,
    )

    private fun assignmentCarrierData(): ProductPageInsiderDiscountSduiUpdatedData = carouselData().copy(type = ComponentType.NO_OP_LAYOUT_ELEMENT)

    private fun batch(): TileBatch {
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(rpcProducts) } returns rpcProducts.associateWith { rpc ->
            EnrichedProductTile(
                productTile = ProductTileData(product = ProductTileData.Product(token = rpc.token.id)),
                brand = null,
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
        latestMembershipState: Membership.State? = Membership.State.ACTIVE,
    ): UnimplementedLayoutCompilerContext {
        val session = mockk<RetailerSessionData>(relaxed = true)
        every { session.retailerToken } returns retailerToken
        every { session.isLoggedOut } returns false

        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val retailerTokenOptional: Token<RETAILER> =
                this@ProductPageInsiderDiscountSduiProducerRecommenderTest.retailerToken
            override val retailer: LayoutRetailer? = LayoutRetailer(latestMembershipState = latestMembershipState)
        }.apply {
            setRequestId("request-id")
            setIdentifier(productToken.id)
            setPlatform(LayoutElement.Platform.WEB)
        }
    }
}
