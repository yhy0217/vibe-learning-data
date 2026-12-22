package com.faire.layout.pages.cart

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
import com.faire.layout.OnClickEventNames.CART_PAGE_RECENTLY_VISITED_PRODUCTS
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.TileBatch
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014
import com.faire.proto.data.CarouselStyle.NavigationControl
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.Spacing
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartPageRecentlyViewedSduiProducerRecommenderTest {
    private val cartPageRecentlyViewedRecommendationService = mockk<CartPageRecentlyViewedRecommendationService>()
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()

    init {
        every { requestInformationProvider.getIfInScope() } returns null
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(any(), any())
        } returns null
    }

    private val recommender = CartPageRecentlyViewedSduiProducerRecommender(
        cartPageRecentlyViewedRecommendationService = cartPageRecentlyViewedRecommendationService,
        productCarouselBuilder = testRecommenderProductCarouselBuilder(
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = requestInformationProvider,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = sduiNavigationLinkResolver,
            ),
        ),
        renderableTileAdaptorResolver = renderableTileAdaptorResolver,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val productTokens = List(3) { Token.generate<PRODUCT>() }

    @Test
    fun `produces returns null when service returns no carousel`() {
        val context = compilerContext(session = retailerSession())
        every {
            cartPageRecentlyViewedRecommendationService.resolveCarousel(
                retailerToken = retailerToken,
                isMultiUserRetailer = any(),
                sourceName = any(),
            )
        } returns null

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces returns updated data populated from the shared service`() {
        val context = compilerContext(session = retailerSession())
        val carousel = CartPageRecentlyViewedRecommendationService.Carousel(
            mainText = "Recently viewed",
            onClickEventName = CART_PAGE_RECENTLY_VISITED_PRODUCTS,
            productTokens = productTokens.map { it.id },
        )
        every {
            cartPageRecentlyViewedRecommendationService.resolveCarousel(
                retailerToken = retailerToken,
                isMultiUserRetailer = any(),
                sourceName = any(),
            )
        } returns carousel

        val data = recommender.produces(context) as CartPageRecentlyViewedData

        assertThat(data.mainText).isEqualTo("Recently viewed")
        assertThat(data.onClickEventName).isEqualTo(CART_PAGE_RECENTLY_VISITED_PRODUCTS)
        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(productTokens)
    }

    @Test
    fun `convert returns empty when no tiles can be recovered from the batch`() {
        val data = CartPageRecentlyViewedData(
            recommenderClassName = "CartPageRecentlyViewedSduiProducerRecommender",
            onClickEventName = CART_PAGE_RECENTLY_VISITED_PRODUCTS,
            mainText = "Recently viewed",
            recoveryKeys = productTokens.map { ProductForEnrichment(token = it) },
        )

        val components = recommender.convert(compilerContext(session = retailerSession()), data, TileBatch.EMPTY)

        assertThat(components).isEmpty()
    }

    @Test
    fun `convert wraps recovered tiles in a CarouselComponent with the supplied title and logging`() {
        stubProductPageUrls()
        val products = productTokens.map { ProductForEnrichment(token = it, impressionId = "imp-${it.id}") }
        val batch = batchReturning(products)
        val data = CartPageRecentlyViewedData(
            recommenderClassName = "CartPageRecentlyViewedSduiProducerRecommender",
            onClickEventName = CART_PAGE_RECENTLY_VISITED_PRODUCTS,
            mainText = "Recently viewed",
            recoveryKeys = products,
        )

        val component = recommender.convert(
            compilerContext(session = retailerSession(), platform = LayoutElement.Platform.WEB),
            data,
            batch,
        ).single()

        assertThat(component.carouselComponent).isNotNull()
        assertThat(component.carouselComponent!!.title?.text)
            .isEqualTo("Recently viewed")
        assertThat(component.loggingData?.componentName).isEqualTo(CART_PAGE_RECENTLY_VISITED_PRODUCTS)
        assertThat(component.carouselComponent!!.tiles).hasSize(productTokens.size)
        assertThat(component.carouselComponent!!.style?.navigationControl)
            .isEqualTo(NavigationControl.DEFAULT_PRIMARY_NAVIGATION_CONTROL)
        val tilesPerSlide = component.carouselComponent!!.style?.tileWidth?.fractional?.responsiveTilesPerSlide
        assertThat(tilesPerSlide?.mobileAndAbove).isEqualTo(2f)
        assertThat(tilesPerSlide?.tabletAndAbove).isEqualTo(3f)
        assertThat(tilesPerSlide?.desktopAndAbove).isEqualTo(5f)
        assertThat(tilesPerSlide?.xLargeAndAbove).isNull()
        assertThat(component.style?.responsiveHorizontalSpacing?.tabletAndAbove).isEqualTo(Spacing.SPACING_NONE)
        assertThat(component.style?.responsiveHorizontalSpacing?.desktopAndAbove).isEqualTo(Spacing.SPACING_NONE)
    }

    @Test
    fun `convert on mobile app keeps the standard tile width and edge-to-edge margins`() {
        stubProductPageUrls()
        val products = productTokens.map { ProductForEnrichment(token = it, impressionId = "imp-${it.id}") }
        val batch = batchReturning(products)
        val data = CartPageRecentlyViewedData(
            recommenderClassName = "CartPageRecentlyViewedSduiProducerRecommender",
            onClickEventName = CART_PAGE_RECENTLY_VISITED_PRODUCTS,
            mainText = "Recently viewed",
            recoveryKeys = products,
        )

        val component = recommender.convert(
            compilerContext(session = retailerSession(), platform = LayoutElement.Platform.APP),
            data,
            batch,
        ).single()

        assertThat(component.carouselComponent!!.style?.tileWidth)
            .isEqualTo(RecommenderProductCarouselBuilder.STANDARD_PRODUCT_CAROUSEL_STYLE.tileWidth)
        assertThat(component.style?.responsiveHorizontalSpacing?.mobileAndAbove).isEqualTo(Spacing.SPACING_NONE)
    }

    @Test
    fun `convert preserves recovery-key order regardless of recovered-map iteration order`() {
        stubProductPageUrls()
        val products = productTokens.map { ProductForEnrichment(token = it, impressionId = "imp-${it.id}") }
        val tilesByProduct = products.associateWith { rpc ->
            EnrichedProductTile(
                productTile = ProductTileData(product = ProductTileData.Product(token = rpc.token.id)),
                brand = null,
                quickAddProductTile = null,
            )
        }
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns
            tilesByProduct.entries.reversed().associate { it.key to it.value }

        val data = CartPageRecentlyViewedData(
            recommenderClassName = "CartPageRecentlyViewedSduiProducerRecommender",
            onClickEventName = CART_PAGE_RECENTLY_VISITED_PRODUCTS,
            mainText = "Recently viewed",
            recoveryKeys = products,
        )

        val component = recommender.convert(compilerContext(session = retailerSession()), data, batch).single()

        val renderedTokens = component.carouselComponent!!.tiles.mapNotNull { tile ->
            tile.productWithBrandInfoTile?.product?.product?.token ?: tile.productTile?.product?.product?.token
        }
        assertThat(renderedTokens).containsExactlyElementsOf(productTokens.map { it.id })
    }

    @Test
    fun `convert adapts tiles to renderable product tiles when the rest of SDUI gate is on`() {
        stubProductPageUrls()
        val adaptor = mockk<LoggedInRenderableProductTileAdaptor>()
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014,
            )
        } returns adaptor
        every { adaptor.adapt(any(), any()) } returns mockk(relaxed = true)

        val component = convertRecoveredCarousel()

        assertThat(component.carouselComponent!!.tiles).hasSize(productTokens.size).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNotNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.productTile).isNull()
        }
    }

    @Test
    fun `convert keeps legacy product tiles when the rest of SDUI gate is off`() {
        stubProductPageUrls()

        val component = convertRecoveredCarousel()

        assertThat(component.carouselComponent!!.tiles).hasSize(productTokens.size).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNull()
        }
    }

    private fun convertRecoveredCarousel(): Component {
        val products = productTokens.map { ProductForEnrichment(token = it, impressionId = "imp-${it.id}") }
        val data = CartPageRecentlyViewedData(
            recommenderClassName = "CartPageRecentlyViewedSduiProducerRecommender",
            onClickEventName = CART_PAGE_RECENTLY_VISITED_PRODUCTS,
            mainText = "Recently viewed",
            recoveryKeys = products,
        )
        return recommender.convert(
            compilerContext(session = retailerSession(), platform = LayoutElement.Platform.APP),
            data,
            batchReturning(products),
        ).single()
    }

    private fun retailerSession(): RetailerSessionData {
        val session = mockk<RetailerSessionData>(relaxed = true)
        every { session.retailerToken } returns retailerToken
        return session
    }

    private fun stubProductPageUrls() {
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.productPage(any(), any()) } returns
            HttpUrl.Builder().scheme("https").host("faire.com").build()
    }

    private fun batchReturning(products: List<ProductForEnrichment>): TileBatch {
        val productTiles = productTokens.map { token ->
            ProductTileData(product = ProductTileData.Product(token = token.id))
        }
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns products.zip(productTiles).associate { (rpc, tile) ->
            rpc to EnrichedProductTile(productTile = tile, brand = null, quickAddProductTile = null)
        }
        return batch
    }

    private fun compilerContext(
        session: SessionData,
        platform: LayoutElement.Platform? = null,
    ): UnimplementedLayoutCompilerContext {
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val isMultiUserRetailer: Boolean = false
        }.apply {
            setRequestId("test-request")
            if (platform != null) {
                setPlatform(platform)
            }
        }
    }
}
