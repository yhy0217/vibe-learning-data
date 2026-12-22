package com.faire.layout.cart

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.enrichment.products.ShouldShowVerticalImageChecker
import com.faire.events.ImpressionsRecorder
import com.faire.layout.CartRecommendationSetting.CART_RECOMMENDATIONS_RPC_CANDIDATE_COUNT
import com.faire.layout.CartRecommendationSetting.SIDE_CART_RECOMMENDATIONS_MAX_PRODUCTS
import com.faire.layout.CartRecommendationSetting.SIDE_CART_RECOMMENDATIONS_MIN_PRODUCTS
import com.faire.layout.LeanProductTilesWithBrands
import com.faire.layout.cart.CartRecommendationResolver.CartRecommendations
import com.faire.layout.cart.CartRecommendationResolver.CartRecommendations.NoRecommendations
import com.faire.layout.cart.CartRecommendationResolver.CartRecommendations.Resolved
import com.faire.layout.cart.CartRecommendationResolver.CartRecommendations.RetrievalError
import com.faire.layout.product_tiles.presentation.LegacyProductTileConverterTestFactory
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptorTestFactory
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorContext
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout_compiler.ComponentDisplayPage.CART_PAGE
import com.faire.layout_compiler.product_tiles.LayoutRpcLeanProductTileAdapter
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_SIDE_CART_261118
import com.faire.proto.data.Image
import com.faire.proto.data.LeanProductTile
import com.faire.proto.layout.LayoutRetailer
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.logging.ProductSurfaceContainer.BOARDS_SAVED_PRODUCTS_SIDE_CART
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileMediaSection.MediaAspectRatio
import com.faire.scope.LegacyRenderingConfig.EVALUATE
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import com.faire.proto.data.RpcProduct as RpcProductProto

@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
internal class SideCartRecommendationsServiceTest {
    private val cartRecommendationResolver = mockk<CartRecommendationResolver>()
    private val layoutRetailerProvider = mockk<ActionScopedOptional<LayoutRetailer>>()
    private val layoutRpcLeanProductTileAdapter = mockk<LayoutRpcLeanProductTileAdapter>()
    private val impressionsRecorder = mockk<ImpressionsRecorder>(relaxed = true)
    private val stringTranslator = mockk<StringTranslator>()
    private val shouldShowVerticalImageChecker = mockk<ShouldShowVerticalImageChecker>()
    private val settings = mockk<Settings>()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()

    private val service = SideCartRecommendationsService(
        cartRecommendationResolver = cartRecommendationResolver,
        layoutRetailerProvider = layoutRetailerProvider,
        layoutRpcLeanProductTileAdapter = layoutRpcLeanProductTileAdapter,
        impressionsRecorder = impressionsRecorder,
        stringTranslator = stringTranslator,
        shouldShowVerticalImageChecker = shouldShowVerticalImageChecker,
        settings = settings,
        sessionDataProvider = sessionDataProvider,
        legacyProductTileConverter = LegacyProductTileConverterTestFactory.create(
            adaptorResolver = renderableTileAdaptorResolver,
            requestInformationProvider = actionScopedRequestInformation,
        ),
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val cartToken = Token.generate<CART>()

    @BeforeEach
    fun setUp() {
        every { sessionDataProvider.get() } returns mockk<RetailerSessionData>()
        every { actionScopedRequestInformation.getIfInScope() } returns null
        every {
            renderableTileAdaptorResolver.getRenderableTileAdaptorOrNull(
                retailerSessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_SIDE_CART_261118,
            )
        } returns null
        every { layoutRetailerProvider.getIfInScope() } returns LayoutRetailer(activeCartToken = cartToken.id)
        every { impressionsRecorder.generateImpressionId() } returns "req-side-cart"
        every { settings.get(SIDE_CART_RECOMMENDATIONS_MAX_PRODUCTS) } returns 3
        every { settings.get(SIDE_CART_RECOMMENDATIONS_MIN_PRODUCTS) } returns 1
        every { settings.get(CART_RECOMMENDATIONS_RPC_CANDIDATE_COUNT) } returns 50
        every { stringTranslator.get("layout.cart.side_cart_recommendations.title") } returns "Complete your cart"
        every { shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken) } returns false
    }

    @Test
    fun `returns ranked tiles up to the configured max`() {
        val products = List(5) { productToken() }
        stubResolver(products)
        stubTiles(products.map { tile(it) })

        val result = call()

        assertThat(result.productTiles.map { it.product?.token }).containsExactly(
            products[0].id,
            products[1].id,
            products[2].id,
        )
        assertThat(result.requestId).isEqualTo("req-side-cart")
        assertThat(result.title).isEqualTo("Complete your cart")
        assertThat(result.showVerticalImagery).isFalse()
    }

    @Test
    fun `copies resolver settings onto the first returned tile`() {
        val products = List(2) { productToken() }
        stubResolver(
            Resolved(
                recommendedProducts = products.map { RpcProductProto(token = it.id) },
                settingsToAssignOnView = listOf("TEST_ASSIGN_ON_VIEW_SETTING"),
            ),
        )
        stubTiles(products.map { tile(it) })

        val result = call()

        with(result) {
            assertThat(productTiles[0].settingsToAssignOnView)
                .containsExactly("TEST_ASSIGN_ON_VIEW_SETTING")
            assertThat(productTiles[1].settingsToAssignOnView).isEmpty()
        }
    }

    @Test
    fun `merges resolver settings with settings already on the tile`() {
        val product = productToken()
        stubResolver(
            Resolved(
                recommendedProducts = listOf(RpcProductProto(token = product.id)),
                settingsToAssignOnView = listOf("TEST_ASSIGN_ON_VIEW_SETTING"),
            ),
        )
        stubTiles(
            listOf(tile(product).copy(settingsToAssignOnView = listOf("EXISTING_SETTING"))),
        )

        val result = call()

        assertThat(result.productTiles.single().settingsToAssignOnView).containsExactly(
            "EXISTING_SETTING",
            "TEST_ASSIGN_ON_VIEW_SETTING",
        )
    }

    @Test
    fun `returns empty response below the minimum`() {
        every { settings.get(SIDE_CART_RECOMMENDATIONS_MIN_PRODUCTS) } returns 4
        val products = List(3) { productToken() }
        stubResolver(products)
        stubTiles(products.map { tile(it) })

        val result = call()

        assertThat(result).isEqualTo(SideCartRecommendationsResponse())
    }

    @Test
    fun `returns empty response when the resolver has no recommendations`() {
        stubResolver(NoRecommendations())

        val result = call()

        assertThat(result).isEqualTo(SideCartRecommendationsResponse())
    }

    @Test
    fun `returns empty response when retrieval fails`() {
        stubResolver(RetrievalError)

        val result = call()

        assertThat(result).isEqualTo(SideCartRecommendationsResponse())
    }

    @Test
    fun `returns empty response when the retailer has no active cart`() {
        every { layoutRetailerProvider.getIfInScope() } returns LayoutRetailer(activeCartToken = null)

        val result = call()

        assertThat(result).isEqualTo(SideCartRecommendationsResponse())
    }

    @Test
    fun `records tile impressions under the requested surface container`() {
        val products = List(2) { productToken() }
        stubResolver(products)
        stubTiles(products.map { tile(it) })

        call(
            productSurfaceContainer = BOARDS_SAVED_PRODUCTS_SIDE_CART,
            productContainerVariant = PRODUCT_CONTAINER_VARIANT_EMPTY,
        )

        verify {
            impressionsRecorder.recordProductTiles(
                recordedImpressionRequest = any(),
                containerName = "brand_side_cart_product_recommendations",
                tiles = any(),
                brandsByToken = any(),
                productSurfaceContainer = BOARDS_SAVED_PRODUCTS_SIDE_CART,
                productContainerVariant = PRODUCT_CONTAINER_VARIANT_EMPTY,
            )
        }
    }

    @Test
    fun `returns only renderable tiles in resolver order when renderable tiles are enabled`() {
        enableRenderableTiles(LoggedInRenderableProductTileAdaptorTestFactory.withoutSession())
        val products = List(3) { productToken() }
        stubResolver(
            Resolved(
                recommendedProducts = products.map { RpcProductProto(token = it.id) },
                settingsToAssignOnView = listOf("TEST_ASSIGN_ON_VIEW_SETTING"),
            ),
        )
        stubTiles(products.map { tile(it) })

        val result = call()

        with(result) {
            assertThat(productTiles).isEmpty()
            assertThat(renderableProductTiles.map { it.metadata?.productToken })
                .containsExactlyElementsOf(products.map { it.id })
            assertThat(renderableProductTiles.first().metadata?.settingsToAssignOnView)
                .contains("TEST_ASSIGN_ON_VIEW_SETTING")
            assertThat(renderableProductTiles).allSatisfy { renderableTile ->
                assertThat(renderableTile.brandInfo).isNull()
                assertThat(renderableTile.productInfo).isNotNull()
            }
        }
    }

    @ParameterizedTest
    @CsvSource("true, PORTRAIT", "false, SQUARE")
    fun `renderable tile media follows the brand's vertical imagery preference`(
        showVerticalImagery: Boolean,
        expectedAspectRatio: MediaAspectRatio,
    ) {
        enableRenderableTiles(LoggedInRenderableProductTileAdaptorTestFactory.withoutSession())
        every { shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken) } returns showVerticalImagery
        val products = List(2) { productToken() }
        stubResolver(products)
        stubTiles(products.map { tile(it) })

        val result = call()

        assertThat(result.showVerticalImagery).isEqualTo(showVerticalImagery)
        assertThat(result.renderableProductTiles.map { it.media?.aspectRatio })
            .containsOnly(expectedAspectRatio)
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `passes the mobile app flag to the renderable tile adaptor`(isMobileApp: Boolean) {
        val adaptor = mockk<LoggedInRenderableProductTileAdaptor>()
        val contexts = mutableListOf<RenderableProductTileAdaptorContext>()
        every { adaptor.adapt(any(), capture(contexts)) } returns RenderableProductTile()
        enableRenderableTiles(adaptor)
        every { actionScopedRequestInformation.getIfInScope() } returns mockk<RequestInformation> {
            every { this@mockk.isMobileApp } returns isMobileApp
        }
        val product = productToken()
        stubResolver(listOf(product))
        stubTiles(listOf(tile(product)))

        call()

        assertThat(contexts.single().isMobileApp).isEqualTo(isMobileApp)
    }

    @Test
    fun `returns only legacy tiles when any tile cannot be adapted to a renderable tile`() {
        val adaptor = mockk<LoggedInRenderableProductTileAdaptor>()
        every { adaptor.adapt(any(), any()) } returns RenderableProductTile() andThen null
        enableRenderableTiles(adaptor)
        val products = List(2) { productToken() }
        stubResolver(products)
        stubTiles(products.map { tile(it) })

        val result = call()

        assertThat(result.productTiles.map { it.product?.token }).containsExactlyElementsOf(products.map { it.id })
        assertThat(result.renderableProductTiles).isEmpty()
    }

    @Test
    fun `returns only legacy tiles when renderable tiles are disabled`() {
        val products = List(2) { productToken() }
        stubResolver(products)
        stubTiles(products.map { tile(it) })

        val result = call()

        assertThat(result.productTiles).hasSize(2)
        assertThat(result.renderableProductTiles).isEmpty()
    }

    private fun enableRenderableTiles(adaptor: LoggedInRenderableProductTileAdaptor) {
        every {
            renderableTileAdaptorResolver.getRenderableTileAdaptorOrNull(
                retailerSessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_SIDE_CART_261118,
            )
        } returns adaptor
    }

    private fun call(
        productSurfaceContainer: ProductSurfaceContainer? = null,
        productContainerVariant: ProductContainerVariant? = null,
    ): SideCartRecommendationsResponse = service.getSideCartRecommendations(
        retailerToken = retailerToken,
        brandToken = brandToken,
        productSurfaceContainer = productSurfaceContainer,
        productContainerVariant = productContainerVariant,
    )

    private fun stubResolver(products: List<Token<PRODUCT>>) {
        stubResolver(Resolved(recommendedProducts = products.map { RpcProductProto(token = it.id) }))
    }

    private fun stubResolver(recommendations: CartRecommendations) {
        every {
            cartRecommendationResolver.resolve(
                retailerToken = retailerToken,
                brandToken = brandToken,
                cartToken = cartToken,
                requestId = "req-side-cart",
                maxNumResults = any(),
            )
        } returns recommendations
    }

    private fun stubTiles(tiles: List<LeanProductTile>) {
        every {
            layoutRpcLeanProductTileAdapter.toLeanProductTiles(
                products = any(),
                renderingConfig = EVALUATE,
                displayPage = CART_PAGE,
            )
        } returns LeanProductTilesWithBrands(products = mapOf(EVALUATE to tiles), brands = mapOf())
    }

    private fun productToken(): Token<PRODUCT> = Token.generate<PRODUCT>()

    private fun tile(productToken: Token<PRODUCT>): LeanProductTile = LeanProductTile(
        product = LeanProductTile.LeanProduct(token = productToken.id, name = "Product ${productToken.id}"),
        bestImage = Image(url = "https://cdn.faire.com/${productToken.id}.jpg", width = 100, height = 100),
    )
}
