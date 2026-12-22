package com.faire.layout.faire_source_atc_mini_shop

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
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_ATC_MINI_SHOP_MAX_RECOMMENDATIONS
import com.faire.layout.OnClickEventNames.ATC_MINI_SHOP_FAIRE_SOURCE_PRODUCT_GRID
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.products.ProductTileContainerStyleApplier
import com.faire.layout.recommendations.FaireSourceAtcMiniShopRecommendationService
import com.faire.layout.recommendations.sdui.testRecommenderProductGridBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.TileBatch
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.FindSimilarProductsMetadata
import com.faire.proto.data.GetFaireSourceAtcMiniShopRequest
import com.faire.proto.data.GridComponent
import com.faire.proto.data.LeanProductTile
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class FaireSourceAtcMiniShopProductGridSduiProducerRecommenderTest {
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>> {
        every { getIfInScope() } returns null
    }
    private val faireSourceAtcMiniShopRecommendationService = mockk<FaireSourceAtcMiniShopRecommendationService>()
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val settings = mockk<Settings> {
        every { get(FAIRE_SOURCE_ATC_MINI_SHOP_MAX_RECOMMENDATIONS) } returns 5L
    }
    private val containerStyleApplier = mockk<ProductTileContainerStyleApplier> {
        every { gridContainerStyle() } returns LeanProductTile.ContainerStyle.DEFAULT
    }
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver> {
        every { getRetailerSettingRenderableTileAdaptorOrNull(any(), any()) } returns null
    }

    private val recommender = FaireSourceAtcMiniShopProductGridSduiProducerRecommender(
        faireSourceAtcMiniShopRecommendationService = faireSourceAtcMiniShopRecommendationService,
        productGridBuilder = testRecommenderProductGridBuilder(
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = actionScopedRequestInformation,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = sduiNavigationLinkResolver,
            ),
            requestInformationProvider = actionScopedRequestInformation,
            containerStyleApplier = containerStyleApplier,
        ),
        renderableTileAdaptorResolver = renderableTileAdaptorResolver,
        settings = settings,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val productTokens = List(3) { Token.generate<PRODUCT>() }

    @Test
    fun `produces returns null when the retailer token is missing`() {
        assertThat(recommender.produces(compilerContext(retailerToken = null))).isNull()
    }

    @Test
    fun `produces returns null when the service returns no grid`() {
        every {
            faireSourceAtcMiniShopRecommendationService.resolveGrid(any(), retailerToken, any())
        } returns null

        assertThat(recommender.produces(compilerContext())).isNull()
    }

    @Test
    fun `produces returns updated data populated from the shared service`() {
        val products = productTokens.map { ProductForEnrichment(token = it) }
        every {
            faireSourceAtcMiniShopRecommendationService.resolveGrid(any(), retailerToken, any())
        } returns FaireSourceAtcMiniShopRecommendationService.Grid(
            rpcProducts = products.map { it.toProto() },
            onClickEventName = "web$ATC_MINI_SHOP_FAIRE_SOURCE_PRODUCT_GRID",
            loggingData = ComponentLoggingData(requestId = "request-id"),
        )

        val data = recommender.produces(compilerContext()) as? FaireSourceAtcMiniShopProductGridUpdatedData
        assertThat(data).isNotNull()
        assertThat(data!!.onClickEventName).isEqualTo("web$ATC_MINI_SHOP_FAIRE_SOURCE_PRODUCT_GRID")
        assertThat(data.recoveryKeys).containsExactlyElementsOf(products)
    }

    @Test
    fun `convert strips find similar metadata and applies 2-4-4-4 column layout`() {
        val grid = convertGrid()

        assertThat(grid.tiles).hasSize(productTokens.size)
        assertThat(grid.tiles).allSatisfy { tile ->
            val product = tile.productWithBrandInfoTile?.product ?: tile.productTile?.product
            assertThat(product?.findSimilarProductsMetadata).isNull()
        }
        with(grid.columnLayout!!.fixed!!.responsiveNumColumns!!) {
            assertThat(mobileAndAbove).isEqualTo(2)
            assertThat(tabletAndAbove).isEqualTo(4)
            assertThat(desktopAndAbove).isEqualTo(4)
            assertThat(xLargeAndAbove).isEqualTo(4)
        }
    }

    @Test
    fun `convert gives tiles the immersive container under grid immersion`() {
        every { containerStyleApplier.gridContainerStyle() } returns LeanProductTile.ContainerStyle.IMMERSIVE

        val grid = convertGrid()

        assertThat(grid.tiles).allSatisfy { tile ->
            val product = tile.productWithBrandInfoTile?.product ?: tile.productTile?.product
            assertThat(product?.containerStyle).isEqualTo(LeanProductTile.ContainerStyle.IMMERSIVE)
        }
    }

    @Test
    fun `convert keeps the rounded container while grid immersion is off`() {
        val grid = convertGrid()

        assertThat(grid.tiles).allSatisfy { tile ->
            val product = tile.productWithBrandInfoTile?.product ?: tile.productTile?.product
            assertThat(product?.containerStyle).isEqualTo(LeanProductTile.ContainerStyle.DEFAULT)
        }
    }

    @Test
    fun `convert adapts tiles to renderable product tiles without find similar when the rest of SDUI gate is on`() {
        val tilesPassedToAdaptor = mutableListOf<ProductTileData>()
        val adaptor = mockk<LoggedInRenderableProductTileAdaptor> {
            every { adapt(capture(tilesPassedToAdaptor), any()) } answers {
                RenderableProductTile(
                    metadata = RenderableProductTileMetadata(productToken = firstArg<ProductTileData>().product?.token),
                )
            }
        }
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014,
            )
        } returns adaptor

        val grid = convertGrid()

        assertThat(grid.tiles.map { it.renderableProductTile?.metadata?.productToken })
            .containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(grid.tiles).allSatisfy { tile ->
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.productTile).isNull()
        }
        assertThat(tilesPassedToAdaptor).hasSize(productTokens.size).allSatisfy { tile ->
            assertThat(tile.findSimilarProductsMetadata).isNull()
        }
    }

    @Test
    fun `convert keeps legacy product tiles when the rest of SDUI gate is off`() {
        val grid = convertGrid()

        assertThat(grid.tiles).hasSize(productTokens.size).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNull()
            assertThat(tile.productWithBrandInfoTile?.product ?: tile.productTile?.product).isNotNull()
        }
    }

    private fun convertGrid(): GridComponent {
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.productPage(any(), any()) } returns HttpUrl.Builder().scheme("https").host("faire.com").build()

        val products = productTokens.map { ProductForEnrichment(token = it) }
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns products.associateWith { rpc ->
            EnrichedProductTile(
                productTile = ProductTileData(
                    product = ProductTileData.Product(token = rpc.token.id),
                    findSimilarProductsMetadata = ProductTileData.FindSimilarProductsMetadata(),
                ),
                brand = null,
                quickAddProductTile = null,
            )
        }

        val data = FaireSourceAtcMiniShopProductGridUpdatedData(
            recommenderClassName = "FaireSourceAtcMiniShopProductGridSduiProducerRecommender",
            onClickEventName = "web$ATC_MINI_SHOP_FAIRE_SOURCE_PRODUCT_GRID",
            recoveryKeys = products,
        )

        return recommender.convert(compilerContext(), data, batch).single().gridComponent!!
    }

    private fun retailerSession(): RetailerSessionData {
        val session = mockk<RetailerSessionData>(relaxed = true)
        every { session.retailerToken } returns retailerToken
        return session
    }

    private fun compilerContext(
        retailerToken: Token<RETAILER>? = this.retailerToken,
    ): UnimplementedLayoutCompilerContext = object : UnimplementedLayoutCompilerContext() {
        override val sessionData: SessionData = retailerSession()
        override val retailerTokenOptional = retailerToken

        init {
            setRequest(
                GetFaireSourceAtcMiniShopRequest(
                    cartToken = "cart-token",
                    productTokens = listOf("p_anchor"),
                ),
            )
            setRequestId("layout-request-id")
        }
    }
}
