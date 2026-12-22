package com.faire.layout.home_feed

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.homepage.HomeFeedProductsService
import com.faire.homepage.HomeFeedProductsService.FeedCachedResultsWithSettings
import com.faire.homepage.critical_restocks.CriticalRestocksFeedExclusions
import com.faire.layout.CoreLayoutSetting.CONDENSED_HOMEPAGE_TILES_ON_MOBILE_260402
import com.faire.layout.OnClickEventNames.HOME_FEED
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorContext
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.products.FindSimilarTilePostProcessor
import com.faire.layout.products.ProductTileContainerStyleApplier
import com.faire.layout.products.ProductTileImageCarouselFields
import com.faire.layout.products.ProductTileImageCarouselHintContext
import com.faire.layout.retailers.RetailerMilestoneDataLoader
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_page_composers.ProductTileImageCarouselExperimentData
import com.faire.layout.server_driven_ui_page_composers.ProductTileImageCarouselExperimentFactory
import com.faire.layout_compiler.TileBatch
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602
import com.faire.proto.data.Action
import com.faire.proto.data.HomeFeedLayoutRequest
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement.Platform
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.RetrievalAndRankingDebugInfoPerProduct
import com.faire.proto.data.RetrievalSourceInfo
import com.faire.proto.data.RetrievalSourcesInfoPerProduct
import com.faire.proto.data.Spacing
import com.faire.proto.data.Tile
import com.faire.proto.data.WebClientSize
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val REQUEST_ID = "test-request-id"
private const val PAGE_SIZE = 20
private val NO_SEARCH = Result.success<FeedCachedResultsWithSettings?>(null)
private val NO_EXCLUSIONS = Result.success(CriticalRestocksFeedExclusions.NONE)

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class HomeFeedGridProducerRecommenderTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val retailerSessionData = FakeRetailerSessionData(retailerToken = retailerToken)

    private val homeFeedProductsService = mockk<HomeFeedProductsService>()
    private val settings = mockk<Settings>()
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>()
    private val urlFactoryBuilder = mockk<UrlFactory.Builder>()
    private val urlFactory = mockk<UrlFactory>()
    private val containerStyleApplier = mockk<ProductTileContainerStyleApplier>()
    private val retailerMilestoneDataLoader = mockk<RetailerMilestoneDataLoader>()
    private val carouselExperimentFactory = mockk<ProductTileImageCarouselExperimentFactory>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val findSimilarTilePostProcessor = mockk<FindSimilarTilePostProcessor>()

    private val recommender = HomeFeedGridProducerRecommender(
        homeFeedProductsService = homeFeedProductsService,
        settings = settings,
        sduiNavigationLinkResolver = sduiNavigationLinkResolver,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        containerStyleApplier = containerStyleApplier,
        carouselExperimentFactory = carouselExperimentFactory,
        renderableTileAdaptorResolver = renderableTileAdaptorResolver,
        findSimilarTilePostProcessor = findSimilarTilePostProcessor,
    )

    @BeforeEach
    fun setUp() {
        every { findSimilarTilePostProcessor.hideForVisualOverwhelmTreatment(any()) } answers { firstArg() }
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = true) } returns urlFactory
        every { urlFactory.productPage(any()) } returns "https://test.com/product/test".toHttpUrl()
        every { sduiNavigationLinkResolver.resolveLink(any()) } returns "/product/test"
        every { containerStyleApplier.applyForGridSurface(any()) } answers { firstArg() }
        every { retailerMilestoneDataLoader.getRetailerMilestone(any(), any()) } returns null
        every { settings.get(retailerSessionData, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103) } returns false
        every { settings.get(retailerSessionData, MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602) } returns false
        every { settings.get(retailerSessionData, CONDENSED_HOMEPAGE_TILES_ON_MOBILE_260402) } returns false
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(any(), any())
        } returns null
        every {
            carouselExperimentFactory.create(
                settings = any(),
                retailerSessionData = any(),
                leanProductTiles = any(),
                isFirstPage = any(),
                hintSeenCount = any(),
            )
        } answers { echoCarouselExperiment(it.invocation.args) }
        every {
            carouselExperimentFactory.getHintSeenCount(retailerToken = any(), isMobileApp = any())
        } answers { echoHintSeenCount(it.invocation.args) }
    }

    /**
     * [ProductTileImageCarouselExperimentFactory] has an internal constructor (per the codebase's
     * `@Inject internal constructor` convention for classes with real dependencies), so this
     * cross-module test can't construct it directly and mocks it instead, mirroring its real
     * `create`/`getHintSeenCount` logic so this test still exercises real carousel behavior; see
     * [ProductTileImageCarouselExperimentFactoryTest] for that logic's own coverage.
     */
    private fun echoCarouselExperiment(args: List<Any?>): ProductTileImageCarouselExperimentData {
        val settingsArg = args[0] as Settings
        val retailerSessionDataArg = args[1] as RetailerSessionData
        val leanProductTilesArg = (args[2] as List<*>).map { it as LeanProductTile }
        val isFirstPageArg = args[3] as Boolean
        val hintSeenCountArg = args[4] as Long

        return ProductTileImageCarouselExperimentData(
            isImageCarouselEnabled = settingsArg.get(retailerSessionDataArg, MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602),
            firstCarouselTileIndex = leanProductTilesArg.indexOfFirst { it.images.size > 1 },
            showHintOnFirstTile = ProductTileImageCarouselFields.shouldShowHintOnFirstTile(
                firstTileImageCount = leanProductTilesArg.firstOrNull()?.images?.size ?: 0,
                isFirstPage = isFirstPageArg,
                hintSeenCount = hintSeenCountArg,
            ),
        )
    }

    private fun echoHintSeenCount(args: List<Any?>): Long {
        val retailerTokenArg = args[0] as Token<RETAILER>
        val isMobileAppArg = args[1] as Boolean

        return ProductTileImageCarouselHintContext.getHintSeenCount(
            retailerMilestoneDataLoader = retailerMilestoneDataLoader,
            retailerToken = retailerTokenArg,
            isMobileApp = isMobileAppArg,
        )
    }

    @Test
    fun `produces returns null when the request is not a HomeFeedLayoutRequest`() {
        val context = createContext(pageNumber = 1).setRequest(null)

        assertThat(recommender.produces(context, NO_SEARCH, NO_EXCLUSIONS)).isNull()
    }

    @Test
    fun `produces returns null when the service has no products for the page`() {
        every {
            homeFeedProductsService.getProductsForPage(
                retailerToken = retailerToken,
                userSessionToken = retailerSessionData.userSessionToken.id,
                requestId = REQUEST_ID,
                pageNumber = 2,
                pageSize = PAGE_SIZE,
                productsSearch = NO_SEARCH,
                excludedProductTokens = setOf(),
            )
        } returns null

        assertThat(recommender.produces(createContext(pageNumber = 2), NO_SEARCH, NO_EXCLUSIONS)).isNull()
    }

    @Test
    fun `produces converts the fetched page into recovery keys preserving search impression ids`() {
        val productsPage = HomeFeedProductsService.HomeFeedProductsPage(
            products = listOf(
                createProduct("p_1"),
                createProduct("p_2"),
            ),
            retrievalAndRankingDebugInfo = null,
            requestId = REQUEST_ID,
            settingsToAssignOnView = listOf("SEARCH_SETTING_1"),
        )
        every {
            homeFeedProductsService.getProductsForPage(
                retailerToken = retailerToken,
                userSessionToken = retailerSessionData.userSessionToken.id,
                requestId = REQUEST_ID,
                pageNumber = 1,
                pageSize = PAGE_SIZE,
                productsSearch = NO_SEARCH,
                excludedProductTokens = setOf(),
            )
        } returns productsPage

        val data = recommender.produces(createContext(pageNumber = 1), NO_SEARCH, NO_EXCLUSIONS)
            as HomeFeedGridData

        assertThat(data.recoveryKeys.map { it.token }).containsExactly("p_1".toToken(), "p_2".toToken())
        assertThat(data.recoveryKeys.map { it.impressionId })
            .containsExactly("impression_p_1", "impression_p_2")
        assertThat(data.settingsToAssignOnView).containsExactly("SEARCH_SETTING_1")
    }

    @Test
    fun `produces passes the Critical Restocks exclusions to the feed service`() {
        val excluded = setOf(Token.generate<PRODUCT>())
        every {
            homeFeedProductsService.getProductsForPage(
                retailerToken = retailerToken,
                userSessionToken = retailerSessionData.userSessionToken.id,
                requestId = REQUEST_ID,
                pageNumber = 1,
                pageSize = PAGE_SIZE,
                productsSearch = NO_SEARCH,
                excludedProductTokens = excluded,
            )
        } returns HomeFeedProductsService.HomeFeedProductsPage(
            products = listOf(createProduct("p_1")),
            retrievalAndRankingDebugInfo = null,
            requestId = REQUEST_ID,
        )

        val data = recommender.produces(
            createContext(pageNumber = 1),
            NO_SEARCH,
            Result.success(CriticalRestocksFeedExclusions(excluded)),
        ) as HomeFeedGridData

        assertThat(data.recoveryKeys.map { it.token }).containsExactly("p_1".toToken())
    }

    @Test
    fun `convert builds one tile wrapper per product in recovery key order`() {
        val context = createContext(pageNumber = 1)
        val data = createGridData(count = 3)

        val components = recommender.convert(context, data, createBatch(data))

        assertThat(components).hasSize(3)
        for ((index, component) in components.withIndex()) {
            assertThat(component.tileWrapperComponent!!.tile!!.productTile!!.product!!.product!!.token)
                .isEqualTo("p_${index + 1}")
            with(component.loggingData!!) {
                assertThat(componentName).isEqualTo(HOME_FEED)
                assertThat(requestId).isEqualTo(REQUEST_ID)
                assertThat(componentType).isEqualTo("TILE_WRAPPER_COMPONENT")
            }
        }
    }

    @Test
    fun `convert preserves debug info alignment when an earlier tile is not recovered`() {
        val data = createGridData(
            count = 3,
            retrievalAndRankingDebugInfoByImpressionId =
            (1..3).associate { index ->
                "impression_p_$index" to RetrievalAndRankingDebugInfoPerProduct(
                    retrievalDebugInfo = RetrievalSourcesInfoPerProduct(
                        selectedSource = RetrievalSourceInfo(namedObjective = "source_$index"),
                    ),
                )
            },
        )
        val batch = createBatch(
            data = data,
            excludedProductCandidateIds = setOf("impression_p_1"),
        )

        val components = recommender.convert(createContext(pageNumber = 1), data, batch)

        val productTokens = components.map {
            it.tileWrapperComponent!!.tile!!.productTile!!.product!!.product!!.token
        }
        assertThat(productTokens).containsExactly("p_2", "p_3")
        val sourceNames = components.map {
            it.tileWrapperComponent!!.tile!!.productTile!!.product!!
                .retrievalAndRankingDebugInfo!!
                .retrievalDebugInfo!!
                .selectedSource!!
                .namedObjective
        }
        assertThat(sourceNames).containsExactly("source_2", "source_3")
    }

    @Test
    fun `convert records feed-absolute tile positions for later pages`() {
        val context = createContext(pageNumber = 3)
        val data = createGridData(count = 2)

        val components = recommender.convert(context, data, createBatch(data))

        val positions = components.map { it.tileWrapperComponent!!.tile!!.loggingData!!.tilePosition }
        assertThat(positions).containsExactly(2 * PAGE_SIZE + 1, 2 * PAGE_SIZE + 2)
    }

    @Test
    fun `first tile gets hardcoded and search assign-on-view settings`() {
        val context = createContext(pageNumber = 1)
        val data = createGridData(count = 3, settingsToAssignOnView = listOf("SEARCH_SETTING_1", "SEARCH_SETTING_2"))

        val components = recommender.convert(context, data, createBatch(data))

        val firstTileSettingNames = components.first().onView.mapNotNull { it.assignSetting?.settingName }
        assertThat(firstTileSettingNames).containsExactly(
            MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103.name,
            CONDENSED_HOMEPAGE_TILES_ON_MOBILE_260402.name,
            "SEARCH_SETTING_1",
            "SEARCH_SETTING_2",
        )
        val condensedAssign = components.first().onView.single {
            it.assignSetting?.settingName == CONDENSED_HOMEPAGE_TILES_ON_MOBILE_260402.name
        }.assignSetting!!
        assertThat(condensedAssign.viewports).containsExactly(WebClientSize.MOBILE)
        assertThat(components.drop(1).flatMap { it.onView }).isEmpty()
    }

    @Test
    fun `tiles seed an explicit false for interactivity so the template's marking keeps wire parity`() {
        val context = createContext(pageNumber = 1)
        val data = createGridData(count = 3)

        val components = recommender.convert(context, data, createBatch(data))

        assertThat(components.map { it.isRequiredForInteractivity }).containsOnly(false)
    }

    @Test
    fun `later batches do not get first-tile assign-on-view settings`() {
        val context = createContext(pageNumber = 2)
        val data = createGridData(count = 3, settingsToAssignOnView = listOf("SEARCH_SETTING_1"))

        val components = recommender.convert(context, data, createBatch(data))

        assertThat(components.flatMap { it.onView }).isEmpty()
    }

    @Test
    fun `forwards isMobileApp to the tile builder based on platform`() {
        val webComponents = recommender.convert(
            createContext(pageNumber = 1),
            createGridData(count = 1),
            createBatch(createGridData(count = 1)),
        )
        assertThat(webComponents.single().tileWrapperComponent!!.tile!!.onClick).isEmpty()

        val appComponents = recommender.convert(
            createContext(pageNumber = 1, platform = Platform.APP),
            createGridData(count = 1),
            createBatch(createGridData(count = 1)),
        )
        assertThat(appComponents.single().tileWrapperComponent!!.tile!!.onClick).containsExactly(
            Action(navigate = NavigateAction(link = "/product/test")),
        )
    }

    @Test
    fun `web with condensed experiment enabled sets responsive variant`() {
        every { settings.get(retailerSessionData, CONDENSED_HOMEPAGE_TILES_ON_MOBILE_260402) } returns true
        val context = createContext(pageNumber = 1)
        val data = createGridData(count = 2)

        val components = recommender.convert(context, data, createBatch(data))

        for (component in components) {
            val productTile = component.tileWrapperComponent!!.tile!!.productTile!!
            assertThat(productTile.variant).isEqualTo(Tile.ProductTileVariant.DISCOVERY_TILE)
            assertThat(productTile.responsiveVariant).isEqualTo(
                Tile.ResponsiveProductTileVariant(
                    mobileAndAbove = Tile.ProductTileVariant.CONDENSED,
                    tabletAndAbove = Tile.ProductTileVariant.DISCOVERY_TILE,
                ),
            )
            assertThat(component.style!!.responsiveBottomSpacing!!.mobileAndAbove).isEqualTo(Spacing.S)
        }
    }

    @Test
    fun `mobile bottom spacing follows the grid immersion setting`() {
        every { settings.get(retailerSessionData, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103) } returns true
        val context = createContext(pageNumber = 1)
        val data = createGridData(count = 1)

        val components = recommender.convert(context, data, createBatch(data))

        assertThat(components.single().style!!.responsiveBottomSpacing!!.mobileAndAbove).isEqualTo(Spacing.XXS)
    }

    @Test
    fun `carousel onView actions land on firstCarouselTileIndex, not on tile 0`() {
        every { settings.get(retailerSessionData, MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602) } returns true
        val context = createContext(pageNumber = 1)
        val data = createGridData(count = 3)
        val batch = createBatch(data, imageCounts = listOf(1, 2, 1))

        val components = recommender.convert(context, data, batch)

        val settingNamesByTile = components.map { it.onView.mapNotNull { action -> action.assignSetting?.settingName } }
        assertThat(settingNamesByTile[0]).doesNotContain(MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602.name)
        assertThat(settingNamesByTile[1]).contains(MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602.name)
        assertThat(settingNamesByTile[2]).doesNotContain(MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602.name)
    }

    @Test
    fun `carousel milestone onView lands on tile 0 when tile 0 is multi-image`() {
        every { settings.get(retailerSessionData, MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602) } returns true
        val context = createContext(pageNumber = 1)
        val data = createGridData(count = 2)
        val batch = createBatch(data, imageCounts = listOf(2, 2))

        val components = recommender.convert(context, data, batch)

        assertThat(components[0].onView.mapNotNull { it.recordMilestone }).hasSize(1)
        assertThat(components[1].onView.mapNotNull { it.recordMilestone }).isEmpty()
    }

    @Test
    fun `convert builds renderable product tiles when the home experiment is enabled`() {
        every { settings.get(retailerSessionData, CONDENSED_HOMEPAGE_TILES_ON_MOBILE_260402) } returns true
        val renderableTile = RenderableProductTile(
            metadata = RenderableProductTileMetadata(productToken = "p_1"),
        )
        val adaptor = mockk<LoggedInRenderableProductTileAdaptor>()
        val capturedContexts = mutableListOf<RenderableProductTileAdaptorContext>()
        every { adaptor.adapt(any(), capture(capturedContexts)) } returns renderableTile
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                retailerSessionData,
                ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929,
            )
        } returns adaptor

        val context = createContext(pageNumber = 1)
        val data = createGridData(count = 2)

        val components = recommender.convert(context, data, createBatch(data))

        assertThat(components).hasSize(2)
        for (component in components) {
            val tile = component.tileWrapperComponent!!.tile!!
            assertThat(tile.renderableProductTile).isEqualTo(renderableTile)
            assertThat(tile.productTile).isNull()
        }
        assertThat(capturedContexts).allSatisfy { capturedContext ->
            assertThat(capturedContext.responsiveVariant).isEqualTo(
                Tile.ResponsiveProductTileVariant(
                    mobileAndAbove = Tile.ProductTileVariant.CONDENSED,
                    tabletAndAbove = Tile.ProductTileVariant.DISCOVERY_TILE,
                ),
            )
        }
    }

    @Test
    fun `convert wraps the find similar visual overwhelm post-processed tiles`() {
        val hiddenTiles = listOf("hidden_1", "hidden_2").map { token ->
            Tile(
                productTile = Tile.SduiProductTile(
                    product = LeanProductTile(product = LeanProductTile.LeanProduct(token = token)),
                ),
            )
        }
        val processedTileInputs = mutableListOf<List<Tile>>()
        every {
            findSimilarTilePostProcessor.hideForVisualOverwhelmTreatment(capture(processedTileInputs))
        } returns hiddenTiles
        val data = createGridData(count = 2)

        val components = recommender.convert(createContext(pageNumber = 1), data, createBatch(data))

        assertThat(processedTileInputs.single().map { it.productTile!!.product!!.product!!.token })
            .containsExactly("p_1", "p_2")
        assertThat(components.map { it.tileWrapperComponent!!.tile }).isEqualTo(hiddenTiles)
    }

    @Test
    fun `convert returns no components when the batch recovered no tiles`() {
        val context = createContext(pageNumber = 1)
        val data = createGridData(count = 2)

        val components = recommender.convert(context, data, TileBatch.EMPTY)

        assertThat(components).isEmpty()
    }

    private fun createContext(
        pageNumber: Int,
        platform: Platform = Platform.WEB,
    ): TestHomeFeedCompilerContext {
        val context = TestHomeFeedCompilerContext(
            sessionDataArg = retailerSessionData,
            retailerTokenArg = retailerToken,
        )
        context
            .setRequest(HomeFeedLayoutRequest())
            .setRequestId(REQUEST_ID)
            .setPlatform(platform)
            .setPageNumber(pageNumber)
            .setPageSize(PAGE_SIZE)
        return context
    }

    private fun createGridData(
        count: Int,
        settingsToAssignOnView: List<String> = listOf(),
        retrievalAndRankingDebugInfoByImpressionId: Map<String, RetrievalAndRankingDebugInfoPerProduct> = mapOf(),
    ): HomeFeedGridData {
        return HomeFeedGridData(
            recoveryKeys = (1..count).map { index ->
                ProductForEnrichment(
                    token = "p_$index".toToken(),
                    impressionId = "impression_p_$index",
                    isPromoted = false,
                )
            },
            retrievalAndRankingDebugInfoByImpressionId = retrievalAndRankingDebugInfoByImpressionId,
            settingsToAssignOnView = settingsToAssignOnView,
            imageCarouselHintSeenCount = 0L,
        )
    }

    private fun createBatch(
        data: HomeFeedGridData,
        imageCounts: List<Int> = listOf(),
        excludedProductCandidateIds: Set<String> = setOf(),
    ): TileBatch {
        return TileBatch.build(
            leanProductTilesByImpressionId = data.recoveryKeys.mapIndexedNotNull { index, product ->
                val impressionId = product.impressionId!!
                if (impressionId in excludedProductCandidateIds) return@mapIndexedNotNull null
                impressionId to LeanProductTile(
                    product = LeanProductTile.LeanProduct(
                        token = product.token.id,
                        brandToken = "b_1",
                        impressionId = product.impressionId,
                    ),
                    images = List(imageCounts.getOrElse(index) { 0 }) { imageIndex ->
                        Image(url = "https://example.com/$index/$imageIndex")
                    },
                )
            }.toMap(),
            leanProductTileBrands = mapOf(),
            quickAddProductTilesByToken = mapOf(),
            brandTilesByToken = mapOf(),
            layoutBrandsByToken = mapOf(),
            brandReviewSummaries = mapOf(),
            insightTilesByToken = mapOf(),
            flashSaleTilesByToken = mapOf(),
            categoryTilesMap = mapOf(),
            imageFanTilesMap = mapOf(),
        )
    }

    private fun createProduct(tokenId: String): ProductForEnrichment {
        return ProductForEnrichment(
            token = tokenId.toToken(),
            promotedBy = listOf(),
            isPromoted = false,
            impressionId = "impression_$tokenId",
        )
    }

    private class TestHomeFeedCompilerContext(
        private val sessionDataArg: SessionData,
        private val retailerTokenArg: Token<RETAILER>,
    ) : UnimplementedLayoutCompilerContext() {
        override val sessionData: SessionData
            get() = sessionDataArg
        override val retailerTokenOptional: Token<RETAILER>
            get() = retailerTokenArg
    }
}
