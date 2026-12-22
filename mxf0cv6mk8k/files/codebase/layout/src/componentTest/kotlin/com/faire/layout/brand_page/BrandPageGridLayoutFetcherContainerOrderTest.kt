package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.UrlFactory
import com.faire.core.executors.FaireExecutors
import com.faire.core.firehose.KinesisFirehoseDependenciesModule
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.localization.ActionScopedLocaleKeyModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.RequestInformation
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.events.ContainerOrderJoinAssertions
import com.faire.events.ImpressionTester
import com.faire.events.ImpressionsRecorder
import com.faire.events.ImpressionsRecorderModule
import com.faire.layout.CoreLayoutSetting
import com.faire.layout.LayoutBrandPageSettings.BRAND_PAGE_GRID_INFINITE_SCROLL_260827
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.ProductTileServiceResults
import com.faire.layout.brand_page.producers.BrandPageGridFilteredComponentsProducerGraph
import com.faire.layout.brand_page.producers.BrandPageGridFilteredComponentsProducerGraphImplementation
import com.faire.layout.brand_page.producers.BrandPageGridGraphExecutor
import com.faire.layout.brand_page.producers.BrandPageGridProductContainerResolver
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.products.ProductTileContainerStyleApplier
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.services.BrandPageNavigationNode
import com.faire.layout.services.BrandPageNavigationNode.NodeType.PRODUCT_RESULTS
import com.faire.layout.services.GetBrandCategoryNavigationResponse
import com.faire.layout.services.NavigationSection
import com.faire.layout.services.NavigationSection.SectionType
import com.faire.layout.tiles.ProductTileComponentsBuilder
import com.faire.layout.tiles.TileService
import com.faire.localization.NoopStringTranslatorModule
import com.faire.product_tiles.ProductTileSetting
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest.Surface
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsResponse
import com.faire.proto.data.GetBrandPageSDUIRefinementsRequest
import com.faire.proto.data.Image
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.SearchMakerProductsRequest
import com.faire.proto.data.Tile
import com.faire.proto.data.TileLoggingData
import com.faire.proto.data.TileWrapperComponent
import com.faire.proto.data.WebClientSize
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.recommendations.activity.BrandPageInteractionLogger
import com.faire.retailers.free_shipping.ImpressionSetting
import com.faire.search.BrandPageRefinementsClient
import com.faire.search.SearchBrandProductsClient
import com.faire.search.client.utils.ResponsePaginationData
import com.faire.search.settings.BrandPageCategoryNavigationUxSetting
import com.faire.search.settings.BrandPageCustomTabCopySetting
import com.faire.search.settings.BrandPageCustomTabDsClassificationSetting
import com.faire.search.settings.BrandPageHideCategoryFiltersAfterSearchXpSetting
import com.faire.search.settings.BrandPageHideFiltersForSmallCatalogsXpSetting
import com.faire.search.settings.BrandPageNewTabDateSectionsEnabledSetting
import com.faire.search.settings.BrandPageNewTabDateSectionsXpSetting
import com.faire.search.settings.BrandPagePreorderTabSetting
import com.faire.search.settings.BrandPageTabIntersectionFiltersXpSetting
import com.faire.search.settings.EnableBrandPageShipDateFilterSetting
import com.faire.search.settings.LimitCandidateSetForBrandProductSearchSetting
import com.faire.settings.FakeSettings
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.test.DefaultFaireTestModule
import com.faire.test.Requirement
import com.faire.vendor.amazon.AmazonKinesisFirehoseModule
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.amazon.KinesisFirehoseClient
import com.faire.webserver.TestActionScopedUrlBindingModule
import com.google.inject.Provides
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.ExecutorService
import com.faire.proto.logging.Surface as LoggingSurface

private val ALL_VIEWPORTS = listOf(
    WebClientSize.MOBILE,
    WebClientSize.TABLET,
    WebClientSize.DESKTOP,
    WebClientSize.XLARGE_DESKTOP,
)

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageGridLayoutFetcherContainerOrderTest {
    private val layoutEntitiesProvider = mockk<LayoutEntitiesProvider>()
    private val productLeadTimeOverridesLoader = mockk<ProductLeadTimeOverridesLoader>()
    private val searchBrandProductsClient = mockk<SearchBrandProductsClient>()
    private val tileService = mockk<TileService>()
    private val productTileComponentsBuilder = mockk<ProductTileComponentsBuilder>(relaxed = true)
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>()
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val productTileContainerStyleApplier = mockk<ProductTileContainerStyleApplier>()
    private val brandPageInteractionLogger = mockk<BrandPageInteractionLogger>(relaxed = true)
    private val brandPageRefinementsClient = mockk<BrandPageRefinementsClient>()
    private val brandPageNavigationFetcher = mockk<BrandPageNavigationFetcher>()
    private val navigationLinkResolver = mockk<SDUINavigationLinkResolver>()
    private val brandPageFeedLayoutCompiler = mockk<BrandPageFeedLayoutCompiler>()
    private val trieWarmup = mockk<BrandPageTrieWarmup>(relaxed = true)

    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(DefaultFaireTestModule(installGsonTypeAdaptersModule = true))
            install(NoopStringTranslatorModule)
            install(TestActionScopedUrlBindingModule)
            install(ImpressionsRecorderModule(bindDefaultImpressionFilters = false))
            install(AmazonKinesisFirehoseModule())
            install(KinesisFirehoseDependenciesModule)
            install(ActionScopedLocaleKeyModule())
            install(TestSessionDataProviderModule())
            install(
                FakeSettings.createModule(
                    definitions = setOf(
                        CoreLayoutSetting,
                        ImpressionSetting,
                        BrandPageCategoryNavigationUxSetting,
                        BrandPageCustomTabCopySetting,
                        BrandPageCustomTabDsClassificationSetting,
                        BrandPageHideCategoryFiltersAfterSearchXpSetting,
                        BrandPageHideFiltersForSmallCatalogsXpSetting,
                        BrandPageNewTabDateSectionsEnabledSetting,
                        BrandPageNewTabDateSectionsXpSetting,
                        BrandPagePreorderTabSetting,
                        BrandPageTabIntersectionFiltersXpSetting,
                        EnableBrandPageShipDateFilterSetting,
                        LimitCandidateSetForBrandProductSearchSetting,
                        ProductTileSetting,
                    ),
                ),
            )
            bind<BrandPageGridFilteredComponentsProducerGraph>()
                .to<BrandPageGridFilteredComponentsProducerGraphImplementation>()
            bind<LayoutEntitiesProvider>().toInstance(layoutEntitiesProvider)
            bind<ProductLeadTimeOverridesLoader>().toInstance(productLeadTimeOverridesLoader)
            bind<SearchBrandProductsClient>().toInstance(searchBrandProductsClient)
            bind<TileService>().toInstance(tileService)
            bind<ProductTileContainerStyleApplier>().toInstance(productTileContainerStyleApplier)
            bind<ProductTileComponentsBuilder>().toInstance(productTileComponentsBuilder)
            bind<RenderableProductTileAdaptorResolver>().toInstance(renderableTileAdaptorResolver)
            bind<BrandPageNavigationFetcher>().toInstance(brandPageNavigationFetcher)
            bind<SDUINavigationLinkResolver>().toInstance(navigationLinkResolver)
            bind<KinesisFirehoseClient>().to<FakeKinesisFirehoseClient>()
        }

        @Provides
        @Singleton
        @BrandPageGridGraphExecutor
        fun provideBrandPageGridGraphExecutor(faireExecutors: FaireExecutors): ExecutorService {
            return faireExecutors.newDirectExecutorService("brand-page-grid-container-order-test")
        }
    }

    @Inject
    private lateinit var brandPageGridFilteredComponentsProducerGraph: BrandPageGridFilteredComponentsProducerGraph

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var impressionsRecorder: ImpressionsRecorder

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private val fetcher by lazy {
        BrandPageGridLayoutFetcher(
            layoutEntitiesProvider = layoutEntitiesProvider,
            sessionDataProvider = sessionDataProvider,
            settings = settings,
            urlFactoryBuilderProvider = urlFactoryBuilderProvider,
            impressionsRecorder = impressionsRecorder,
            actionScopedRequestInformation = actionScopedRequestInformation,
            brandPageInteractionLogger = brandPageInteractionLogger,
            brandPageRefinementsClient = brandPageRefinementsClient,
            brandPageGridFilteredComponentsProducerGraph = brandPageGridFilteredComponentsProducerGraph,
            brandPageFeedLayoutCompiler = brandPageFeedLayoutCompiler,
            trieWarmup = trieWarmup,
        )
    }

    private val brandToken = Token.generate<BRAND>()
    private val requestInformation = mockk<RequestInformation>()
    private val urlFactory = mockk<UrlFactory>()
    private val urlFactoryBuilder = mockk<UrlFactory.Builder>()

    init {
        every { layoutEntitiesProvider.getLayoutBrand(brandToken) } returns LayoutBrand(active = true)
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(any(), any())
        } returns null
        every { actionScopedRequestInformation.getOrThrow() } returns requestInformation
        every { requestInformation.isMobileApp } returns false
        every { requestInformation.isIosApp } returns false
        every { requestInformation.isAndroidApp } returns false
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = true) } returns urlFactory
        every { productTileContainerStyleApplier.applyForGridSurface(any()) } answers { firstArg() }
        every { urlFactory.brandPage(any<Token<BRAND>>()) } returns "https://www.faire.com/brand/b_test".toHttpUrl()
        every { navigationLinkResolver.resolveLink(any()) } answers { firstArg<HttpUrl>().toString() }
        every {
            brandPageNavigationFetcher.getNavigation(
                brandToken = brandToken,
                clientSize = SearchMakerProductsRequest.ClientSize.MOBILE,
                selectedCategoryKey = null,
                query = null,
            )
        } returns navigationResponseWithShortcut()
    }

    @Test
    @Requirement("CPL-1-1", "CPL-7-1", "CPL-12-1", "CPL-13-1", "CPL-18-1")
    fun `records container order for the returned grid page against its product impressions`() {
        val product1 = Token.generate<PRODUCT>()
        val product2 = Token.generate<PRODUCT>()
        sessionDataProvider.setLoggedOutUser()
        stubProductPipelineWithTiles(product1, product2)

        recordFilteredComponents(filteredComponentsRequest(pageNumber = 2L, surface = Surface.LANDING))

        val storedRequestId = impressionTester.getImpressionRequests().single().requestId
        val productImpressions = impressionTester.getProductImpressions()
        val containerPositions = impressionTester.getContainerPositions()
        assertThat(productImpressions.map { it.productToken }).containsExactly(product1.id, product2.id)
        assertThat(containerPositions.map { it.layoutViewport }.distinct())
            .containsExactlyInAnyOrderElementsOf(ALL_VIEWPORTS)
        assertThat(containerPositions).allSatisfy { row ->
            assertThat(row.rootDataFetchId).isEqualTo(storedRequestId)
            assertThat(row.pageNumber).isEqualTo(2)
            assertThat(row.surface).isEqualTo(LoggingSurface.BRAND_PAGE)
            assertThat(row.containerId).isNotBlank()
        }
        assertThat(containerPositions.groupBy { it.layoutViewport }.values).allSatisfy { rows ->
            assertThat(rows.map { it.containerPosition }).containsExactlyElementsOf(1..rows.size)
        }
        ContainerOrderJoinAssertions.assertProductImpressionsJoinContainerOrderRows(
            containerOrderRows = containerPositions,
            productImpressions = productImpressions,
            productSurfaceContainer = ProductSurfaceContainer.BRAND_PAGE_PRODUCTS,
        )
    }

    @Test
    @Requirement("CPL-12-1")
    fun `records container order against brand product search results for the search surface`() {
        sessionDataProvider.setLoggedOutUser()
        stubProductPipelineWithTiles(Token.generate<PRODUCT>(), surface = Surface.SEARCH)

        recordFilteredComponents(filteredComponentsRequest(query = "candles", surface = Surface.SEARCH))

        val productImpressions = impressionTester.getProductImpressions()
        val containerPositions = impressionTester.getContainerPositions()
        assertThat(containerPositions).isNotEmpty().allSatisfy { row ->
            assertThat(row.pageNumber).isEqualTo(1)
            assertThat(row.surface).isEqualTo(LoggingSurface.BRAND_PRODUCT_SEARCH_RESULTS)
        }
        ContainerOrderJoinAssertions.assertProductImpressionsJoinContainerOrderRows(
            containerOrderRows = containerPositions,
            productImpressions = productImpressions,
            productSurfaceContainer = ProductSurfaceContainer.BRAND_PRODUCT_SEARCH_RESULTS_PRODUCTS,
        )
    }

    @Test
    @Requirement("CPL-6-1", "CPL-18-1")
    fun `records the nav carousel first on the grid page that carries it`() {
        sessionDataProvider.setRetailerUser()
        settingsMutator.writeSingleValue(BRAND_PAGE_GRID_INFINITE_SCROLL_260827, false)
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602, false)
        stubProductPipelineWithTiles(Token.generate<PRODUCT>(), Token.generate<PRODUCT>())

        val response = recordFilteredComponents(
            filteredComponentsRequest(clientSize = GetBrandPageSDUIRefinementsRequest.ClientSize.MOBILE),
        )

        val carousel = response.layoutComponents!!.components.single { it.carouselComponent != null }
        val productImpressions = impressionTester.getProductImpressions()
        val mobileRows = impressionTester.getContainerPositions()
            .filter { it.layoutViewport == WebClientSize.MOBILE }
            .sortedBy { it.containerPosition }
        assertThat(mobileRows.first().componentCount).isEqualTo(carousel.carouselComponent!!.tiles.size)
        assertThat(mobileRows.drop(1).sumOf { it.componentCount }).isEqualTo(productImpressions.size)
    }

    private fun recordFilteredComponents(request: GetBrandPageSDUIFilteredComponentsRequest): GetBrandPageSDUIFilteredComponentsResponse =
        actionScopedRequestInformationProvider.enteringActionScope {
            fetcher.getFilteredComponents(brandToken = brandToken, request = request)
        }

    private fun stubProductPipelineWithTiles(vararg productTokens: Token<PRODUCT>, surface: Surface = Surface.LANDING) {
        val productSurfaceContainer = BrandPageGridProductContainerResolver.resolve(surface).productSurfaceContainer
        every {
            searchBrandProductsClient.searchBrandProducts(
                caller = any(),
                brandToken = any(),
                retailerToken = any(),
                paginationData = any(),
                query = any(),
                category = any(),
                requestId = any(),
                filterKeys = any(),
                includeSalesPaused = any(),
                rankingBoost = any(),
                returnRetrievalAndRankingDebugInfo = any(),
                referrer = any(),
                returnSettingsToAssignOnGridView = any(),
                productContainerDefinition = any(),
            )
        } returns SearchBrandProductsClient.SearchBrandProductResponse(
            productTokens = productTokens.toList(),
            paginationData = ResponsePaginationData(
                pageNumber = 1L,
                pageSize = 24L,
                pageCount = 1L,
                totalResults = productTokens.size.toLong(),
            ),
            requestId = null,
            settingsToAssignOnGridView = setOf(),
            retrievalAndRankingDebugInfo = null,
            cachedRequestId = null,
        )
        every {
            tileService.fetchLeanProductTilesWithoutImpressionRecording(any(), any(), any(), any(), any())
        } returns ProductTileServiceResults(
            productTiles = productTokens.map { LeanProductTile(product = LeanProductTile.LeanProduct(token = it.id)) },
            brands = mapOf(),
        )
        every {
            productTileComponentsBuilder.buildProductTileComponents(
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
            )
        } returns productTokens.map { tileComponent(it.id, productSurfaceContainer) }
    }

    private fun filteredComponentsRequest(
        pageNumber: Long = 1L,
        clientSize: GetBrandPageSDUIRefinementsRequest.ClientSize? = null,
        query: String? = null,
        surface: Surface = Surface.LANDING,
    ): GetBrandPageSDUIFilteredComponentsRequest {
        return GetBrandPageSDUIFilteredComponentsRequest(
            brandToken = brandToken.id,
            paginationData = RequestPaginationData(pageNumber = pageNumber, pageSize = 24L),
            clientSize = clientSize,
            query = query,
            surface = surface,
        )
    }

    private fun tileComponent(
        productToken: String,
        productSurfaceContainer: ProductSurfaceContainer = ProductSurfaceContainer.BRAND_PAGE_PRODUCTS,
    ): Component {
        return Component(
            loggingData = ComponentLoggingData(
                componentType = "TILE_WRAPPER_COMPONENT",
                componentContainerDefinition = ComponentContainerDefinition(
                    productContainerDefinition = ProductContainerDefinition(
                        productSurfaceContainer = productSurfaceContainer,
                    ),
                ),
            ),
            tileWrapperComponent = TileWrapperComponent(
                tile = Tile(
                    loggingData = TileLoggingData(instanceIdentifier = productToken),
                ),
            ),
        )
    }

    private fun navigationResponseWithShortcut(): GetBrandCategoryNavigationResponse {
        return GetBrandCategoryNavigationResponse(
            sections = listOf(
                NavigationSection(
                    displayName = "Categories",
                    sectionType = SectionType.AVAILABLE_TO_SHIP,
                    nodes = listOf(
                        BrandPageNavigationNode(
                            key = "category:homedecor",
                            displayName = "Home decor",
                            nodeType = PRODUCT_RESULTS,
                            renderAsShortcut = true,
                            image = Image(
                                url = "https://faire.com/square.jpg",
                                width = 56,
                                height = 56,
                                type = Image.Type.MOBILE,
                            ),
                        ),
                    ),
                ),
            ),
            shouldShowVerticalImage = false,
        )
    }
}
