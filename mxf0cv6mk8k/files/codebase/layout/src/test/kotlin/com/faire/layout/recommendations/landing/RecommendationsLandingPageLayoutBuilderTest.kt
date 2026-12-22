package com.faire.layout.recommendations.landing

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.events.ComponentContainerData
import com.faire.events.ImpressionsRecorder
import com.faire.events.ImpressionsRecorder.RecordedImpressionRequest
import com.faire.layout.OnClickEventNames.RECOMMENDATIONS_LANDING_PAGE_BUY_IT_AGAIN_PRODUCTS_GRID
import com.faire.layout.ProductTileServiceResults
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.products.FindSimilarTilePostProcessor
import com.faire.layout.products.testFindSimilarTilePostProcessor
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.tiles.TileService
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.FindSimilarProductsMetadata
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.LeanProductTile.Brand
import com.faire.proto.data.LeanProductTile.LeanProduct
import com.faire.proto.data.RecommendationsLandingPageType
import com.faire.proto.data.RecommendationsLandingPageType.BUY_IT_AGAIN_PRODUCTS
import com.faire.proto.data.RecommendationsLandingPageType.RECENTLY_VIEWED_PRODUCTS
import com.faire.proto.data.Tile
import com.faire.proto.data.UserMilestone.RetailerMilestone.SEARCH_FIND_SIMILAR_DECLUTTERED_SEEN
import com.faire.proto.data.ViewLayout
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.scope.LegacyRenderingConfig
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import io.mockk.verify
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val REQUEST_ID = "request-id"
private const val REQUEST_STRING = "type=BUY_IT_AGAIN_PRODUCTS"

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class RecommendationsLandingPageLayoutBuilderTest {
    private val tileService = mockk<TileService>()
    private val stringTranslator = mockk<StringTranslator>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>()
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val impressionsRecorder = mockk<ImpressionsRecorder>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val retailerSession = mockk<RetailerSessionData>(relaxed = true)
    private val storedImpressionRequests = mutableListOf<StoredImpressionRequest>()
    private val recordedTileBatches = mutableListOf<RecordedTileBatch>()

    private val builder = createBuilder(findSimilarTilePostProcessor = testFindSimilarTilePostProcessor())

    private val brandToken = Token.generate<BRAND>()
    private val productTokens = List(3) { Token.generate<PRODUCT>() }

    @BeforeEach
    fun setUp() {
        val urlFactory = mockk<UrlFactory>()
        every {
            urlFactory.productPage(productToken = any(), emailLinkName = any(), productOptionToken = any())
        } returns "https://www.faire.com/product/p".toHttpUrl()
        val urlFactoryBuilder = mockk<UrlFactory.Builder>()
        every { urlFactoryBuilder.build(viewOnTheWeb = any(), alwaysIncludeLoginToken = any()) } returns urlFactory
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { sduiNavigationLinkResolver.resolveLink(any()) } answers { firstArg<HttpUrl>().toString() }
        every { requestInformationProvider.getIfInScope() } returns null
        stubRenderableTileAdaptor(adaptor = null)
        every { stringTranslator.get("layout.recommendations_landing_page.buy_it_again_products.title") } returns
            "Buy it again"
        every {
            impressionsRecorder.storeImpressionRequest(
                requestString = any(),
                path = any(),
                requestId = any(),
                cachedRequestId = any(),
                resultSetId = any(),
                componentContainerData = any(),
                rootDataFetchId = any(),
                serviceDataFetchId = any(),
            )
        } answers {
            val stored = StoredImpressionRequest(
                requestString = arg(0),
                path = arg(1),
                requestId = arg(2),
                componentContainerData = arg(5),
            )
            storedImpressionRequests += stored
            RecordedImpressionRequest(path = stored.path, requestId = stored.requestId, cachedRequestId = null)
        }
        every {
            impressionsRecorder.recordProductTiles(
                recordedImpressionRequest = any(),
                containerName = any(),
                tiles = any(),
                brandsByToken = any(),
                overridePositionsByImpressionId = any(),
                productSurfaceContainer = any(),
                productContainerVariant = any(),
                originatingDataFetchIdByImpressionId = any(),
            )
        } answers {
            recordedTileBatches += RecordedTileBatch(
                recordedImpressionRequest = arg(0),
                containerName = arg(1),
                tileCount = arg<List<LeanProductTile>>(2).size,
                productSurfaceContainer = arg(5),
                productContainerVariant = arg(6),
            )
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `builds a single grid section with one tile per product and records impressions`() {
        every {
            tileService.fetchLeanProductTilesWithoutImpressionRecording(
                productTokens = productTokens.map { it.id },
                displayPage = ComponentDisplayPage.RECOMMENDATIONS_LANDING_PAGE,
                renderingConfig = LegacyRenderingConfig.DISCOVER,
                filterRestrictedProducts = any(),
                renderingConfigContext = any(),
            )
        } returns tileResults(productTokens)

        val viewLayout = buildViewLayout(BUY_IT_AGAIN_PRODUCTS, productTokens)

        assertThat(viewLayout.id).isEqualTo(RecommendationsLandingPageLayoutBuilder.VIEW_INSTANCE_IDENTIFIER)
        assertThat(viewLayout.loggingData!!.viewDisplayPage).isEqualTo(DisplayPageType.RECOMMENDATIONS_LANDING_PAGE)
        assertThat(viewLayout.loggingData!!.requestId).isEqualTo(REQUEST_ID)
        assertThat(viewLayout.content).hasSize(1)

        val component = viewLayout.content.single().layoutSection!!.components.single()
        val grid = component.gridComponent!!
        assertThat(grid.tiles).hasSize(productTokens.size)
        assertThat(grid.title!!.text).isEqualTo("Buy it again")
        assertThat(component.loggingData!!.componentName)
            .isEqualTo(RECOMMENDATIONS_LANDING_PAGE_BUY_IT_AGAIN_PRODUCTS_GRID)
        assertThat(component.loggingData!!.requestId).isEqualTo(REQUEST_ID)
        assertThat(component.loggingData!!.componentContainerDefinition!!.productContainerDefinition)
            .satisfies({
                assertThat(it!!.productSurfaceContainer).isEqualTo(ProductSurfaceContainer.RECOMMENDATIONS_LANDING_GRID)
                assertThat(it.productContainerVariant)
                    .isEqualTo(ProductContainerVariant.RECOMMENDATIONS_LANDING_GRID_BUY_IT_AGAIN_PRODUCTS)
            })

        val storedImpressionRequest = StoredImpressionRequest(
            requestString = REQUEST_STRING,
            path = "layout-v3-recommendations-landing-page",
            requestId = REQUEST_ID,
            componentContainerData = listOf(
                ComponentContainerData.forProduct(
                    productSurfaceContainer = ProductSurfaceContainer.RECOMMENDATIONS_LANDING_GRID,
                    productContainerVariant = ProductContainerVariant.RECOMMENDATIONS_LANDING_GRID_BUY_IT_AGAIN_PRODUCTS,
                ),
            ),
        )
        assertThat(storedImpressionRequests).containsExactly(storedImpressionRequest)
        assertThat(recordedTileBatches).containsExactly(
            RecordedTileBatch(
                recordedImpressionRequest = RecordedImpressionRequest(
                    path = storedImpressionRequest.path,
                    requestId = REQUEST_ID,
                    cachedRequestId = null,
                ),
                containerName = RECOMMENDATIONS_LANDING_PAGE_BUY_IT_AGAIN_PRODUCTS_GRID,
                tileCount = productTokens.size,
                productSurfaceContainer = ProductSurfaceContainer.RECOMMENDATIONS_LANDING_GRID,
                productContainerVariant = ProductContainerVariant.RECOMMENDATIONS_LANDING_GRID_BUY_IT_AGAIN_PRODUCTS,
            ),
        )
    }

    @Test
    fun `hides find similar on grid tiles when the visual overwhelm treatment hides it`() {
        every {
            tileService.fetchLeanProductTilesWithoutImpressionRecording(
                productTokens = productTokens.map { it.id },
                displayPage = ComponentDisplayPage.RECOMMENDATIONS_LANDING_PAGE,
                renderingConfig = LegacyRenderingConfig.DISCOVER,
                filterRestrictedProducts = any(),
                renderingConfigContext = any(),
            )
        } returns tileResults(productTokens, findSimilarProductsMetadata = FindSimilarProductsMetadata())

        val viewLayout = buildViewLayout(
            type = BUY_IT_AGAIN_PRODUCTS,
            productTokens = productTokens,
            builder = createBuilder(
                findSimilarTilePostProcessor = testFindSimilarTilePostProcessor(hideFindSimilar = true),
            ),
        )

        val tiles = viewLayout.content.single().layoutSection!!.components.single().gridComponent!!.tiles
        assertThat(tiles.map { it.productWithBrandInfoTile!!.product!!.findSimilarProductsMetadata })
            .containsOnly(null)
        assertThat(tiles.map { tile -> tile.onView.mapNotNull { it.recordMilestone?.milestone } }).containsExactly(
            listOf(SEARCH_FIND_SIMILAR_DECLUTTERED_SEEN),
            listOf(),
            listOf(),
        )
    }

    @Test
    fun `emits legacy product tiles when the renderable tile gate is off`() {
        stubTileService(productTokens)

        val tiles = buildViewLayout(BUY_IT_AGAIN_PRODUCTS, productTokens).gridTiles()

        assertThat(tiles).hasSize(productTokens.size).allSatisfy({ tile ->
            assertThat(tile.productWithBrandInfoTile).isNotNull()
            assertThat(tile.renderableProductTile).isNull()
        })
    }

    @Test
    fun `emits renderable product tiles when the renderable tile gate is on`() {
        stubTileService(productTokens)
        val adaptor = mockk<LoggedInRenderableProductTileAdaptor>()
        every { adaptor.adapt(any(), any()) } returns mockk(relaxed = true)
        stubRenderableTileAdaptor(adaptor = adaptor)

        val tiles = buildViewLayout(BUY_IT_AGAIN_PRODUCTS, productTokens).gridTiles()

        assertThat(tiles).hasSize(productTokens.size).allSatisfy({ tile ->
            assertThat(tile.renderableProductTile).isNotNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
        })
    }

    @Test
    fun `does not resolve the renderable tile gate when there are no products`() {
        buildViewLayout(RECENTLY_VIEWED_PRODUCTS, listOf())

        verify(exactly = 0) {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(any(), any())
        }
    }

    @Test
    fun `returns an empty landing page without fetching tiles when there are no products`() {
        val viewLayout = buildViewLayout(RECENTLY_VIEWED_PRODUCTS, listOf())

        assertThat(viewLayout.content).isEmpty()
        assertThat(viewLayout.loggingData!!.viewDisplayPage).isEqualTo(DisplayPageType.RECOMMENDATIONS_LANDING_PAGE)
        assertThat(storedImpressionRequests).containsExactly(
            StoredImpressionRequest(
                requestString = REQUEST_STRING,
                path = "layout-v3-recommendations-landing-page",
                requestId = REQUEST_ID,
                componentContainerData = listOf(
                    ComponentContainerData.forProduct(
                        productSurfaceContainer = ProductSurfaceContainer.RECOMMENDATIONS_LANDING_GRID,
                        productContainerVariant = ProductContainerVariant.RECOMMENDATIONS_LANDING_GRID_RECENTLY_VIEWED_PRODUCTS,
                    ),
                ),
            ),
        )
        assertThat(recordedTileBatches).isEmpty()
    }

    @Test
    fun `returns an empty landing page when no tiles could be resolved`() {
        every {
            tileService.fetchLeanProductTilesWithoutImpressionRecording(
                productTokens = any(),
                displayPage = any(),
                renderingConfig = any(),
                filterRestrictedProducts = any(),
                renderingConfigContext = any(),
            )
        } returns ProductTileServiceResults(productTiles = listOf(), brands = mapOf())

        val viewLayout = buildViewLayout(BUY_IT_AGAIN_PRODUCTS, productTokens)

        assertThat(viewLayout.content).isEmpty()
        assertThat(storedImpressionRequests).containsExactly(
            StoredImpressionRequest(
                requestString = REQUEST_STRING,
                path = "layout-v3-recommendations-landing-page",
                requestId = REQUEST_ID,
                componentContainerData = listOf(
                    ComponentContainerData.forProduct(
                        productSurfaceContainer = ProductSurfaceContainer.RECOMMENDATIONS_LANDING_GRID,
                        productContainerVariant = ProductContainerVariant.RECOMMENDATIONS_LANDING_GRID_BUY_IT_AGAIN_PRODUCTS,
                    ),
                ),
            ),
        )
        assertThat(recordedTileBatches).isEmpty()
    }

    @Test
    fun `excludes tiles with unresolved brands from the grid and impression recording`() {
        val tokensWithKnownBrand = productTokens.take(2)
        val tokenWithMissingBrand = productTokens[2]
        every {
            tileService.fetchLeanProductTilesWithoutImpressionRecording(
                productTokens = productTokens.map { it.id },
                displayPage = ComponentDisplayPage.RECOMMENDATIONS_LANDING_PAGE,
                renderingConfig = LegacyRenderingConfig.DISCOVER,
                filterRestrictedProducts = any(),
                renderingConfigContext = any(),
            )
        } returns ProductTileServiceResults(
            productTiles = productTokens.map {
                LeanProductTile(
                    product = LeanProduct(
                        token = it.id,
                        brandToken = if (it == tokenWithMissingBrand) Token.generate<BRAND>().id else brandToken.id,
                    ),
                )
            },
            brands = mapOf(brandToken.id to Brand(token = brandToken.id, name = "Test Brand")),
        )

        val viewLayout = buildViewLayout(BUY_IT_AGAIN_PRODUCTS, productTokens)

        val component = viewLayout.content.single().layoutSection!!.components.single()
        assertThat(component.gridComponent!!.tiles).hasSize(tokensWithKnownBrand.size)
        assertThat(recordedTileBatches.single().tileCount).isEqualTo(tokensWithKnownBrand.size)
    }

    private fun createBuilder(
        findSimilarTilePostProcessor: FindSimilarTilePostProcessor,
    ): RecommendationsLandingPageLayoutBuilder {
        return RecommendationsLandingPageLayoutBuilder(
            tileService = tileService,
            stringTranslator = stringTranslator,
            urlFactoryBuilderProvider = urlFactoryBuilderProvider,
            sduiNavigationLinkResolver = sduiNavigationLinkResolver,
            requestInformationProvider = requestInformationProvider,
            impressionsRecorder = impressionsRecorder,
            findSimilarTilePostProcessor = findSimilarTilePostProcessor,
            renderableTileAdaptorResolver = renderableTileAdaptorResolver,
        )
    }

    private fun buildViewLayout(
        type: RecommendationsLandingPageType,
        productTokens: List<Token<PRODUCT>>,
        builder: RecommendationsLandingPageLayoutBuilder = this.builder,
    ): ViewLayout {
        return builder.buildViewLayout(
            retailerSessionData = retailerSession,
            type = type,
            productTokens = productTokens,
            requestId = REQUEST_ID,
            requestString = REQUEST_STRING,
        )
    }

    private fun ViewLayout.gridTiles(): List<Tile> {
        return content.single().layoutSection!!.components.single().gridComponent!!.tiles
    }

    private fun stubTileService(productTokens: List<Token<PRODUCT>>) {
        every {
            tileService.fetchLeanProductTilesWithoutImpressionRecording(
                productTokens = productTokens.map { it.id },
                displayPage = ComponentDisplayPage.RECOMMENDATIONS_LANDING_PAGE,
                renderingConfig = LegacyRenderingConfig.DISCOVER,
                filterRestrictedProducts = any(),
                renderingConfigContext = any(),
            )
        } returns tileResults(productTokens)
    }

    private fun stubRenderableTileAdaptor(adaptor: LoggedInRenderableProductTileAdaptor?) {
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = retailerSession,
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014,
            )
        } returns adaptor
    }

    private fun tileResults(
        productTokens: List<Token<PRODUCT>>,
        findSimilarProductsMetadata: FindSimilarProductsMetadata? = null,
    ): ProductTileServiceResults {
        return ProductTileServiceResults(
            productTiles = productTokens.map {
                LeanProductTile(
                    product = LeanProduct(token = it.id, brandToken = brandToken.id),
                    findSimilarProductsMetadata = findSimilarProductsMetadata,
                )
            },
            brands = mapOf(brandToken.id to Brand(token = brandToken.id, name = "Test Brand")),
        )
    }

    private data class StoredImpressionRequest(
        val requestString: String,
        val path: String,
        val requestId: String,
        val componentContainerData: List<ComponentContainerData>,
    )

    private data class RecordedTileBatch(
        val recordedImpressionRequest: RecordedImpressionRequest?,
        val containerName: String?,
        val tileCount: Int,
        val productSurfaceContainer: ProductSurfaceContainer?,
        val productContainerVariant: ProductContainerVariant?,
    )
}
