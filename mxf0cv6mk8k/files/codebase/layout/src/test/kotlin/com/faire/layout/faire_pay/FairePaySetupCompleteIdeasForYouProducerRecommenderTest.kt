package com.faire.layout.faire_pay

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.layout.OnClickEventNames.FAIRE_PAY_SETUP_COMPLETE_IDEAS_FOR_YOU_PRODUCTS_GRID
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.testRecommenderProductGridBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014
import com.faire.proto.data.FairePaySetupCompleteLayoutRequest
import com.faire.proto.data.Spacing
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.SearchRecommendedProductsClient
import com.faire.search.SearchRecommendedProductsClient.ProductRecommendationResponse
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val REQUEST_ID = "request_123"
private const val MAX_IDEAS_FOR_YOU_TILES = 10

@TagProductArea(ProductArea.FAIRE_PAY)
internal class FairePaySetupCompleteIdeasForYouProducerRecommenderTest {

    private val retailerToken = Token.generate<RETAILER>()
    private val searchRecommendedProductsClient = mockk<SearchRecommendedProductsClient>()
    private val stringTranslator = mockk<StringTranslator>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()

    init {
        every { stringTranslator.get(any<String>()) } answers { firstArg() }
        every { actionScopedRequestInformation.getIfInScope() } returns null
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(any(), any())
        } returns null
    }

    private val recommender = FairePaySetupCompleteIdeasForYouProducerRecommender(
        searchRecommendedProductsClient = searchRecommendedProductsClient,
        productGridBuilder = testRecommenderProductGridBuilder(
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = actionScopedRequestInformation,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = sduiNavigationLinkResolver,
            ),
            requestInformationProvider = actionScopedRequestInformation,
        ),
        stringTranslator = stringTranslator,
        renderableTileAdaptorResolver = renderableTileAdaptorResolver,
    )

    @Test
    fun `produces returns null when the retailer token is missing`() {
        val context = context(retailerToken = null)

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces returns null when no products are recommended`() {
        every {
            searchRecommendedProductsClient.getHomeFeedRecommendationsForFairePaySetupComplete(
                retailerToken = retailerToken.id,
                requestId = REQUEST_ID,
                maxNumResults = MAX_IDEAS_FOR_YOU_TILES,
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.FAIRE_PAY_SETUP_COMPLETE_IDEAS_FOR_YOU_GRID,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } returns ProductRecommendationResponse(requestId = REQUEST_ID, rpcProducts = listOf())

        assertThat(recommender.produces(context())).isNull()
    }

    @Test
    fun `produces requests at most MAX_IDEAS_FOR_YOU_TILES and populates recovery keys from the response`() {
        val products = List(6) { ProductForEnrichment(token = "p_$it".toToken()) }
        every {
            searchRecommendedProductsClient.getHomeFeedRecommendationsForFairePaySetupComplete(
                retailerToken = retailerToken.id,
                requestId = REQUEST_ID,
                maxNumResults = MAX_IDEAS_FOR_YOU_TILES,
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.FAIRE_PAY_SETUP_COMPLETE_IDEAS_FOR_YOU_GRID,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } returns ProductRecommendationResponse(requestId = REQUEST_ID, rpcProducts = products.map { it.toProto() })

        val data = recommender.produces(context()) as FairePaySetupCompleteIdeasForYouData

        assertThat(data.recoveryKeys).isEqualTo(products)
    }

    @Test
    fun `convert returns empty when no tiles can be recovered from the batch`() {
        val data = FairePaySetupCompleteIdeasForYouData(recoveryKeys = listOf(ProductForEnrichment(token = "p_1".toToken())))

        val components = recommender.convert(context(), data, TileBatch.EMPTY)

        assertThat(components).isEmpty()
    }

    @Test
    fun `convert builds a product tile grid with the ideas-for-you title and logging`() {
        stubUrlFactory()
        val products = List(6) { ProductForEnrichment(token = "p_$it".toToken()) }
        val batch = stubBatch(products)
        val data = FairePaySetupCompleteIdeasForYouData(recoveryKeys = products)

        val component = recommender.convert(context(), data, batch).single()

        val grid = component.gridComponent!!
        assertThat(grid.tiles).hasSize(products.size)
        assertThat(grid.gridTitle?.slateTextSegments?.single()?.content).isEqualTo("layout.ideas_for_you.title")
        assertThat(component.loggingData?.componentName).isEqualTo(FAIRE_PAY_SETUP_COMPLETE_IDEAS_FOR_YOU_PRODUCTS_GRID)
    }

    @Test
    fun `convert caps columns per viewport and clips the grid to four rows on mobile and two rows elsewhere`() {
        stubUrlFactory()
        val products = List(6) { ProductForEnrichment(token = "p_$it".toToken()) }
        val batch = stubBatch(products)
        val data = FairePaySetupCompleteIdeasForYouData(recoveryKeys = products)

        val grid = recommender.convert(context(), data, batch).single().gridComponent!!

        val columns = grid.columnLayout?.fixed?.responsiveNumColumns
        assertThat(columns?.mobileAndAbove).isEqualTo(2)
        assertThat(columns?.tabletAndAbove).isEqualTo(4)
        assertThat(columns?.desktopAndAbove).isEqualTo(5)

        assertThat(grid.truncationBehaviour?.clip?.maxRows).isEqualTo(2)
        assertThat(grid.responsiveTruncationBehaviour?.mobileAndAbove?.clip?.maxRows).isEqualTo(4)
        assertThat(grid.responsiveTruncationBehaviour?.tabletAndAbove?.clip?.maxRows).isEqualTo(2)
    }

    @Test
    fun `convert adds mobile-only horizontal padding to the grid container to match the carousel's built-in mobile padding`() {
        stubUrlFactory()
        val products = List(6) { ProductForEnrichment(token = "p_$it".toToken()) }
        val batch = stubBatch(products)
        val data = FairePaySetupCompleteIdeasForYouData(recoveryKeys = products)

        val component = recommender.convert(context(), data, batch).single()

        val horizontalSpacing = component.style?.responsiveHorizontalSpacing
        assertThat(horizontalSpacing?.mobileAndAbove).isEqualTo(Spacing.R)
        assertThat(horizontalSpacing?.tabletAndAbove).isEqualTo(Spacing.SPACING_NONE)
        assertThat(horizontalSpacing?.desktopAndAbove).isNull()
    }

    @Test
    fun `convert preserves recovery-key order regardless of recovered-map iteration order`() {
        stubUrlFactory()
        val products = List(6) { ProductForEnrichment(token = "p_$it".toToken()) }
        val tilesByProduct = products.associateWith { enrichedTileFor(it) }
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns
            tilesByProduct.entries.reversed().associate { it.key to it.value }

        val data = FairePaySetupCompleteIdeasForYouData(recoveryKeys = products)

        val grid = recommender.convert(context(), data, batch).single().gridComponent!!

        val renderedTokens = grid.tiles.mapNotNull { tile ->
            tile.productWithBrandInfoTile?.product?.product?.token ?: tile.productTile?.product?.product?.token
        }
        assertThat(renderedTokens).containsExactlyElementsOf(products.map { it.token.id })
    }

    @Test
    fun `convert adapts tiles to renderable product tiles when the rest of SDUI gate is on`() {
        stubUrlFactory()
        val adaptor = mockk<LoggedInRenderableProductTileAdaptor>()
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014,
            )
        } returns adaptor
        every { adaptor.adapt(any(), any()) } returns mockk(relaxed = true)
        val products = List(6) { ProductForEnrichment(token = "p_$it".toToken()) }
        val data = FairePaySetupCompleteIdeasForYouData(recoveryKeys = products)

        val grid = recommender.convert(context(), data, stubBatch(products)).single().gridComponent!!

        assertThat(grid.tiles).hasSize(products.size).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNotNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.productTile).isNull()
        }
    }

    @Test
    fun `convert keeps legacy product tiles when the rest of SDUI gate is off`() {
        stubUrlFactory()
        val products = List(6) { ProductForEnrichment(token = "p_$it".toToken()) }
        val data = FairePaySetupCompleteIdeasForYouData(recoveryKeys = products)

        val grid = recommender.convert(context(), data, stubBatch(products)).single().gridComponent!!

        assertThat(grid.tiles).hasSize(products.size).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNull()
            assertThat(tile.productWithBrandInfoTile ?: tile.productTile).isNotNull()
        }
    }

    private fun stubUrlFactory() {
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.productPage(any(), any()) } returns HttpUrl.Builder().scheme("https").host("faire.com").build()
    }

    private fun stubBatch(products: List<ProductForEnrichment>): TileBatch {
        val tilesByProduct = products.associateWith { enrichedTileFor(it) }
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(any()) } answers {
            firstArg<List<ProductForEnrichment>>().mapNotNull { product ->
                tilesByProduct[product]?.let { product to it }
            }.toMap()
        }
        return batch
    }

    private fun enrichedTileFor(rpc: ProductForEnrichment): EnrichedProductTile = EnrichedProductTile(
        productTile = ProductTileData(product = ProductTileData.Product(token = rpc.token.id)),
        brand = null,
        quickAddProductTile = null,
    )

    private fun context(retailerToken: Token<RETAILER>? = this.retailerToken): LayoutCompilerContext {
        val context = TestFairePaySetupCompleteContext(retailerTokenArg = retailerToken)
        context.setRequest(FairePaySetupCompleteLayoutRequest())
        context.setRequestId(REQUEST_ID)
        return context
    }

    private class TestFairePaySetupCompleteContext(
        private val retailerTokenArg: Token<RETAILER>?,
    ) : UnimplementedLayoutCompilerContext() {
        override val sessionData: SessionData =
            retailerTokenArg?.let { FakeRetailerSessionData(retailerToken = it) } ?: FakeLoggedOutSessionData
        override val retailerTokenOptional: Token<RETAILER>?
            get() = retailerTokenArg
    }
}
