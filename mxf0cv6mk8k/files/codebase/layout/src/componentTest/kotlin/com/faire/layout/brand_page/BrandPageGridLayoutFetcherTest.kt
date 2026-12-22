package com.faire.layout.brand_page

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.executors.FaireExecutors
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.WriteModeAdjudicator
import com.faire.events.ComponentContainerData
import com.faire.events.ImpressionsRecorder
import com.faire.layout.CoreLayoutSetting.BRAND_PAGE_GRID_SDUI_ENABLED_260706
import com.faire.layout.CoreLayoutSetting.DUAL_WRITE_SDUI_TEXT_SIBLINGS_261106
import com.faire.layout.CoreLayoutSetting.ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001
import com.faire.layout.LayoutBrandPageSettings.BRAND_PAGE_GRID_INFINITE_SCROLL_260827
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.LayoutSectionEnums.ComponentWidths
import com.faire.layout.ProductTileServiceResults
import com.faire.layout.brand_page.producers.BrandPageGridFilteredComponentsProducerGraph
import com.faire.layout.brand_page.producers.BrandPageGridFilteredComponentsProducerGraphImplementation
import com.faire.layout.brand_page.producers.BrandPageGridFilteredComponentsProducerModule
import com.faire.layout.brand_page.producers.BrandPageGridGraphExecutor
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
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602
import com.faire.proto.data.Component
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.FilterSection
import com.faire.proto.data.FilterablePaginatedSection
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest.Surface
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsResponse
import com.faire.proto.data.GetBrandPageSDUIRefinementsRequest
import com.faire.proto.data.GetBrandPageSDUIRefinementsResponse
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutComponents
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.PaginationData
import com.faire.proto.data.RefinementContainer
import com.faire.proto.data.RefinementPill
import com.faire.proto.data.RefinementSection
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.RetrievalAndRankingDebugInfo
import com.faire.proto.data.RetrievalDebugInfo
import com.faire.proto.data.RetrievalQuery
import com.faire.proto.data.SearchMakerProductsRequest
import com.faire.proto.data.Tile
import com.faire.proto.data.TileLoggingData
import com.faire.proto.data.TileWrapperComponent
import com.faire.proto.data.WebClientSize
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.recommendations.activity.BrandPageInteractionLogger
import com.faire.search.BrandPageRefinementsClient
import com.faire.search.FakeBrandProductTypeaheadTrieServiceClient
import com.faire.search.SearchBrandProductsClient
import com.faire.search.client.utils.ResponsePaginationData
import com.faire.search.settings.BrandPageCategoryNavigationUxSetting.BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514
import com.faire.settings.Settings
import com.faire.test.DefaultFaireTestModule
import com.faire.test.Requirement
import com.faire.webserver.TestActionScopedUrlBindingModule
import com.google.inject.Provides
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScope
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.NullSource
import org.junit.jupiter.params.provider.ValueSource
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

private const val INTERACTIVITY_TILE_COUNT = 5
private val BRAND_PAGE_URL: HttpUrl = "https://www.faire.com/brand/b_test".toHttpUrl()
private val TEST_RETRIEVAL_QUERY = RetrievalQuery(
    namedObjective = "brand_page_objective",
    namedQuery = "brand_page_query",
    rawQuery = "{\"query\": \"candles\"}",
)
private val TEST_DEBUG_INFO = RetrievalAndRankingDebugInfo(
    retrievalDebugInfo = RetrievalDebugInfo(
        queries = listOf(TEST_RETRIEVAL_QUERY),
    ),
)

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageGridLayoutFetcherTest {
    private val layoutEntitiesProvider = mockk<LayoutEntitiesProvider>()
    private val productLeadTimeOverridesLoader = mockk<ProductLeadTimeOverridesLoader>()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val settings = mockk<Settings>()
    private val searchBrandProductsClient = mockk<SearchBrandProductsClient>()
    private val tileService = mockk<TileService>()
    private val productTileComponentsBuilder = mockk<ProductTileComponentsBuilder>(relaxed = true)
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>()
    private val impressionsRecorder = mockk<ImpressionsRecorder>(relaxed = true)
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val productTileContainerStyleApplier = mockk<ProductTileContainerStyleApplier>()
    private val brandPageInteractionLogger = mockk<BrandPageInteractionLogger>(relaxed = true)
    private val brandPageRefinementsClient = mockk<BrandPageRefinementsClient>()
    private val brandPageNavigationFetcher = mockk<BrandPageNavigationFetcher>()
    private val navigationLinkResolver = mockk<SDUINavigationLinkResolver>()

    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(DefaultFaireTestModule())
            install(NoopStringTranslatorModule)
            install(TestActionScopedUrlBindingModule)
            bind<BrandPageGridFilteredComponentsProducerGraph>()
                .to<BrandPageGridFilteredComponentsProducerGraphImplementation>()
            bind<SessionDataProvider>().toInstance(sessionDataProvider)
            bind<SearchBrandProductsClient>().toInstance(searchBrandProductsClient)
            bind<TileService>().toInstance(tileService)
            bind<ProductTileContainerStyleApplier>().toInstance(productTileContainerStyleApplier)
            bind<ProductTileComponentsBuilder>().toInstance(productTileComponentsBuilder)
            bind<RenderableProductTileAdaptorResolver>().toInstance(renderableTileAdaptorResolver)
            bind<Settings>().toInstance(settings)
            bind<BrandPageNavigationFetcher>().toInstance(brandPageNavigationFetcher)
            bind<SDUINavigationLinkResolver>().toInstance(navigationLinkResolver)
            bind<LayoutEntitiesProvider>().toInstance(layoutEntitiesProvider)
            bind<ProductLeadTimeOverridesLoader>().toInstance(productLeadTimeOverridesLoader)
        }

        @Provides
        @Singleton
        @BrandPageGridGraphExecutor
        fun provideBrandPageGridGraphExecutor(faireExecutors: FaireExecutors): ExecutorService {
            return faireExecutors.newDirectExecutorService("brand-page-grid-graph-test")
        }
    }

    @Inject
    private lateinit var brandPageGridFilteredComponentsProducerGraph: BrandPageGridFilteredComponentsProducerGraph

    @Inject
    private lateinit var faireExecutors: FaireExecutors

    @Inject
    private lateinit var actionScope: ActionScope

    private val brandPageFeedLayoutCompiler = mockk<BrandPageFeedLayoutCompiler>()
    private val trieServiceClient = FakeBrandProductTypeaheadTrieServiceClient()
    private val warmupTasks = ConcurrentLinkedQueue<Runnable>()
    private var warmupExecutor: Executor = Executor { warmupTasks.add(it) }
    private val trieWarmup = BrandPageTrieWarmup(
        client = trieServiceClient.createClient(),
        writeModeAdjudicator = mockk<WriteModeAdjudicator> { every { isReadOnly() } returns false },
        requestInformation = actionScopedRequestInformation,
        executor = Executor { warmupExecutor.execute(it) },
    )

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

    @Test
    fun `filtered grid returns while Search warm-up is blocked on the managed executor`() {
        searchBrandProductsClient.stubSearchReturningPagination()
        stubEmptyProductPipeline()
        assertGridReturnsDuringBlockedWarmup(
            faireExecutors = faireExecutors,
            actionScope = actionScope,
            trieServiceClient = trieServiceClient,
            setWarmupExecutor = { warmupExecutor = it },
            fetchGrid = { fetcher.getFilteredComponents(brandToken, filteredComponentsRequest()) },
        )
    }

    private val brandToken = Token.generate<BRAND>()
    private val sessionData = mockk<SessionData>()
    private val requestInformation = mockk<RequestInformation>()
    private val urlFactory = mockk<UrlFactory>()
    private val urlFactoryBuilder = mockk<UrlFactory.Builder>()

    init {
        every { layoutEntitiesProvider.getLayoutBrand(brandToken) } returns LayoutBrand(active = true)
        every { sessionDataProvider.get() } returns sessionData
        every { sessionDataProvider.getOrThrow() } returns sessionData
        every { sessionData.retailerToken } returns null
        every { sessionData.brandOrEditAsBrandToken } returns null
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(any(), any())
        } returns null
        every { settings.get(any<SessionData>(), BRAND_PAGE_GRID_SDUI_ENABLED_260706) } returns true
        every { settings.get(any<RetailerSessionData>(), BRAND_PAGE_GRID_INFINITE_SCROLL_260827) } returns false
        every { settings.get(DUAL_WRITE_SDUI_TEXT_SIBLINGS_261106) } returns false
        every { settings.get(any<RetailerSessionData>(), MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103) } returns false
        every { actionScopedRequestInformation.getOrThrow() } returns requestInformation
        every { actionScopedRequestInformation.getIfInScope() } returns requestInformation
        every { requestInformation.isPerfDarkReads } returns false
        every { requestInformation.isMobileApp } returns false
        every { requestInformation.isIosApp } returns false
        every { requestInformation.isAndroidApp } returns false
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = true) } returns urlFactory
        every {
            productTileComponentsBuilder.getNumTilesRequiredForInteractivity(any())
        } returns INTERACTIVITY_TILE_COUNT
        every { productTileContainerStyleApplier.applyForGridSurface(any()) } answers { firstArg() }
        every {
            impressionsRecorder.storeImpressionRequest(
                request = any<GetBrandPageSDUIFilteredComponentsRequest>(),
                path = any(),
                requestId = any(),
                cachedRequestId = any(),
                componentContainerData = any(),
            )
        } returns ImpressionsRecorder.RecordedImpressionRequest(
            path = "/api/v3/layout/brand-page-filtered-components",
            requestId = "recorded-req",
            cachedRequestId = null,
        )
        every { urlFactory.brandPage(any<Token<BRAND>>()) } returns BRAND_PAGE_URL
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
    @Requirement("BPIS-21")
    fun `returns ViewLayout with one FilterablePaginatedSection when setting is on and brand is active`() {
        val viewLayout = fetcher.getViewLayout(brandToken, Surface.LANDING)

        assertThat(viewLayout.content).hasSize(1)
        assertThat(viewLayout.content[0].filterablePaginatedSection).isNotNull()
        assertThat(viewLayout.content[0].filterablePaginatedSection!!.filterBarConfiguration!!.filterBarMode)
            .isEqualTo(FilterablePaginatedSection.FilterBarConfiguration.FilterBarMode.STATIC)
        assertThat(viewLayout.content[0].filterablePaginatedSection!!.pageFetchMode).isNull()
        assertThat(viewLayout.loggingData!!.viewDisplayPage).isEqualTo(DisplayPageType.BRAND_DETAILS_PAGE)
        assertThat(viewLayout.id).isEqualTo(brandToken.id)
    }

    @Test
    fun `sets on-demand pageFetchMode on the ViewLayout section for iOS landing`() {
        every { requestInformation.isIosApp } returns true

        val viewLayout = fetcher.getViewLayout(brandToken, Surface.LANDING)

        val pageFetchMode = viewLayout.content.single().filterablePaginatedSection!!.pageFetchMode!!
        val logEvent = pageFetchMode.onDemand!!.onButtonPressAction.single().logEvent!!
        assertThat(logEvent.eventName).isEqualTo("brand_page-show_more_products-click")
        assertThat(logEvent.parameters).containsExactly(brandToken.id)
    }

    @Test
    fun `sets automatic pageFetchMode on the ViewLayout section for android search`() {
        every { requestInformation.isAndroidApp } returns true

        val viewLayout = fetcher.getViewLayout(brandToken, Surface.SEARCH)

        assertThat(viewLayout.content.single().filterablePaginatedSection!!.pageFetchMode!!.automatic).isNotNull()
    }

    @Test
    fun `sets scroll away filter bar mode on mobile app when nav ux treatment is on regardless of surface`() {
        stubNavUxTreatment()
        every { requestInformation.isMobileApp } returns true

        listOf(Surface.LANDING, Surface.CATEGORY_NAVIGATION, Surface.SEARCH, null).forEach { surface ->
            val viewLayout = fetcher.getViewLayout(brandToken, surface)

            assertThat(viewLayout.content.single().filterablePaginatedSection!!.filterBarConfiguration!!.filterBarMode)
                .isEqualTo(FilterablePaginatedSection.FilterBarConfiguration.FilterBarMode.SCROLL_AWAY)
        }
    }

    @Test
    fun `sets static filter bar mode on mobile app when nav ux treatment is off`() {
        stubNavUxTreatment()
        every {
            settings.get(any<RetailerSessionData>(), BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514)
        } returns false
        every { requestInformation.isMobileApp } returns true

        val viewLayout = fetcher.getViewLayout(brandToken, Surface.LANDING)

        assertThat(viewLayout.content.single().filterablePaginatedSection!!.filterBarConfiguration!!.filterBarMode)
            .isEqualTo(FilterablePaginatedSection.FilterBarConfiguration.FilterBarMode.STATIC)
    }

    @Test
    fun `sets static filter bar mode on non mobile app when nav ux treatment is on`() {
        stubNavUxTreatment()

        val viewLayout = fetcher.getViewLayout(brandToken, Surface.LANDING)

        assertThat(viewLayout.content.single().filterablePaginatedSection!!.filterBarConfiguration!!.filterBarMode)
            .isEqualTo(FilterablePaginatedSection.FilterBarConfiguration.FilterBarMode.STATIC)
    }

    @Test
    fun `leaves ViewLayout section pageFetchMode unset when surface is missing`() {
        every { requestInformation.isIosApp } returns true

        val viewLayout = fetcher.getViewLayout(brandToken, surface = null)

        assertThat(viewLayout.content.single().filterablePaginatedSection!!.pageFetchMode).isNull()
    }

    @Test
    fun `throws not found when brand does not exist`() {
        every { layoutEntitiesProvider.getLayoutBrand(brandToken) } throws notFound(brandToken)

        assertThatThrownBy { fetcher.getViewLayout(brandToken, Surface.LANDING) }.isNotFound()
    }

    @Test
    fun `throws not found when brand is inactive`() {
        every { layoutEntitiesProvider.getLayoutBrand(brandToken) } returns LayoutBrand(active = false)

        assertThatThrownBy { fetcher.getViewLayout(brandToken, Surface.LANDING) }.isNotFound()
    }

    @Test
    @Requirement("BPIS-16")
    fun `throws not found when setting is off`() {
        every { settings.get(any<SessionData>(), BRAND_PAGE_GRID_SDUI_ENABLED_260706) } returns false

        assertThatThrownBy { fetcher.getViewLayout(brandToken, Surface.LANDING) }.isNotFound()
    }

    @Test
    fun `throws not found when there is no session`() {
        every { sessionDataProvider.get() } returns null

        assertThatThrownBy { fetcher.getViewLayout(brandToken, Surface.LANDING) }.isNotFound()
    }

    @Test
    fun `builds menu and bar from refinement container and passes through selectedKeyCount`() {
        val refinementSections = listOf(
            RefinementSection(
                singleSelect = RefinementSection.SingleSelect(),
                fieldName = FilterSection.FieldName.WHOLESALE_PRICE,
                displayHeader = "Price",
            ),
        )
        val containerPills = listOf(
            RefinementPill(
                toggle = RefinementPill.Toggle(
                    key = "top_shop",
                    displayName = "Top Shop",
                    state = RefinementPill.State.SELECTED,
                ),
                fieldName = FilterSection.FieldName.TOP_SHOP,
            ),
        )
        every {
            brandPageRefinementsClient.getBrandPageRefinements(
                brandToken = brandToken,
                retailerToken = null,
                query = "candles",
                filterKeys = listOf("top_shop"),
                clientSize = null,
            )
        } returns BrandPageRefinementsClient.BrandPageRefinementsResponse(
            refinementContainer = RefinementContainer(
                refinementSections = refinementSections,
                refinementPills = containerPills,
            ),
            totalProductsCount = 42L,
            formattedTotalProductsCount = "42",
            selectedKeyCount = 3,
        )

        val response = fetcher.getRefinements(
            brandToken = brandToken,
            request = GetBrandPageSDUIRefinementsRequest(
                brandToken = brandToken.id,
                query = "candles",
                filterKeys = listOf("top_shop"),
            ),
        )

        with(response) {
            assertThat(bar!!.refinementPills).isEqualTo(containerPills)
            val firstSection = menu!!.sections.first()
            assertThat(firstSection.fieldName).isEqualTo(FilterSection.FieldName.QUICK_TOGGLES)
            assertThat(firstSection.refinementPillList!!.refinementPills).isEqualTo(containerPills)
            assertThat(firstSection.viewports).containsExactly(WebClientSize.MOBILE, WebClientSize.TABLET)
            assertThat(menu!!.sections.drop(1)).isEqualTo(refinementSections)
            assertThat(totalResultsCount).isEqualTo(42L)
            assertThat(formattedTotalResultsCount).isEqualTo("42")
            assertThat(selectedKeyCount).isEqualTo(3)
        }
    }

    @Test
    fun `unfiltered brand page landing passes through selectedKeyCount of zero for default All Products pill`() {
        val containerPills = listOf(
            RefinementPill(
                toggle = RefinementPill.Toggle(
                    key = "category:All Products",
                    displayName = "All",
                    state = RefinementPill.State.SELECTED,
                ),
                fieldName = FilterSection.FieldName.TOP_CATEGORY_PILLS,
            ),
        )
        every {
            brandPageRefinementsClient.getBrandPageRefinements(
                brandToken = brandToken,
                retailerToken = null,
                query = null,
                filterKeys = listOf(),
                clientSize = null,
            )
        } returns BrandPageRefinementsClient.BrandPageRefinementsResponse(
            refinementContainer = RefinementContainer(
                refinementPills = containerPills,
            ),
            totalProductsCount = 10L,
            formattedTotalProductsCount = "10",
            selectedKeyCount = 0,
        )

        val response = fetcher.getRefinements(
            brandToken = brandToken,
            request = GetBrandPageSDUIRefinementsRequest(
                brandToken = brandToken.id,
            ),
        )

        assertThat(response.selectedKeyCount).isEqualTo(0)
    }

    @Test
    fun `excludes category pills from the menu quick toggles while keeping them in the bar`() {
        val categoryPill = RefinementPill(
            toggle = RefinementPill.Toggle(
                key = "category:Apparel",
                displayName = "Apparel",
            ),
            fieldName = FilterSection.FieldName.TOP_CATEGORY_PILLS,
        )
        val topShopPill = RefinementPill(
            toggle = RefinementPill.Toggle(
                key = "top_shop",
                displayName = "Top Shop",
                state = RefinementPill.State.SELECTED,
            ),
            fieldName = FilterSection.FieldName.TOP_SHOP,
        )
        every {
            brandPageRefinementsClient.getBrandPageRefinements(
                brandToken = brandToken,
                retailerToken = null,
                query = "candles",
                filterKeys = listOf("top_shop"),
                clientSize = null,
            )
        } returns BrandPageRefinementsClient.BrandPageRefinementsResponse(
            refinementContainer = RefinementContainer(
                refinementPills = listOf(categoryPill, topShopPill),
            ),
            totalProductsCount = 42L,
            formattedTotalProductsCount = "42",
            selectedKeyCount = 1,
        )

        val response = fetcher.getRefinements(
            brandToken = brandToken,
            request = GetBrandPageSDUIRefinementsRequest(
                brandToken = brandToken.id,
                query = "candles",
                filterKeys = listOf("top_shop"),
            ),
        )

        assertThat(response.bar!!.refinementPills).containsExactly(categoryPill, topShopPill)
        val quickTogglesSection = response.menu!!.sections.first { it.fieldName == FilterSection.FieldName.QUICK_TOGGLES }
        assertThat(quickTogglesSection.refinementPillList!!.refinementPills).containsExactly(topShopPill)
    }

    @Test
    fun `keeps the sorting popover pill in the bar when the nav ux treatment is off`() {
        stubRefinementsWithSortingPopoverPill()

        val response = fetcher.getRefinements(
            brandToken = brandToken,
            request = GetBrandPageSDUIRefinementsRequest(
                brandToken = brandToken.id,
                clientSize = GetBrandPageSDUIRefinementsRequest.ClientSize.DESKTOP,
            ),
        )

        assertThat(response.bar!!.refinementPills.map { it.fieldName })
            .containsExactly(FilterSection.FieldName.SORTING, FilterSection.FieldName.TOP_SHOP)
        assertThat(sortingMenuSection(response).viewports)
            .containsExactly(WebClientSize.MOBILE, WebClientSize.TABLET)
    }

    @Test
    fun `omits the refinement bar on mobile when the nav ux treatment is off`() {
        stubRefinementsWithSortingPopoverPill()

        val response = fetcher.getRefinements(
            brandToken = brandToken,
            request = GetBrandPageSDUIRefinementsRequest(
                brandToken = brandToken.id,
                clientSize = GetBrandPageSDUIRefinementsRequest.ClientSize.MOBILE,
            ),
        )

        assertThat(response.bar!!.refinementPills).isEmpty()
        assertThat(sortingMenuSection(response).viewports)
            .containsExactly(WebClientSize.MOBILE, WebClientSize.TABLET)
    }

    @Test
    fun `keeps the refinement bar on mobile when the nav ux treatment is on`() {
        stubNavUxTreatment()
        stubRefinementsWithSortingPopoverPill()

        val response = fetcher.getRefinements(
            brandToken = brandToken,
            request = GetBrandPageSDUIRefinementsRequest(
                brandToken = brandToken.id,
                clientSize = GetBrandPageSDUIRefinementsRequest.ClientSize.MOBILE,
            ),
        )

        assertThat(response.bar!!.refinementPills.map { it.fieldName })
            .containsExactly(FilterSection.FieldName.TOP_SHOP)
        assertThat(response.bar!!.refinementPills).allMatch { it.popover == null }
        assertThat(sortingMenuSection(response).viewports).isEmpty()
    }

    @Test
    fun `keeps the sorting popover pill in the bar on desktop when the nav ux treatment is on`() {
        stubNavUxTreatment()
        stubRefinementsWithSortingPopoverPill()

        val response = fetcher.getRefinements(
            brandToken = brandToken,
            request = GetBrandPageSDUIRefinementsRequest(
                brandToken = brandToken.id,
                clientSize = GetBrandPageSDUIRefinementsRequest.ClientSize.DESKTOP,
            ),
        )

        assertThat(response.bar!!.refinementPills.map { it.fieldName })
            .containsExactly(FilterSection.FieldName.SORTING, FilterSection.FieldName.TOP_SHOP)
        assertThat(response.bar!!.refinementPills.first { it.fieldName == FilterSection.FieldName.SORTING }.popover)
            .isNotNull()
        assertThat(sortingMenuSection(response).viewports)
            .containsExactly(WebClientSize.MOBILE, WebClientSize.TABLET)
    }

    @Test
    @Requirement("BPIS-25")
    fun `advertises automatic pageFetchMode on the grid shell when infinite scroll is enabled`() {
        stubInfiniteScrollEnabled()

        val viewLayout = fetcher.getViewLayout(brandToken, Surface.LANDING)

        assertThat(viewLayout.content.single().filterablePaginatedSection!!.pageFetchMode!!.automatic).isNotNull()
    }

    @Test
    @Requirement("BPIS-29")
    fun `treatment filtered components use the feed compiler and do not search on the control graph`() {
        stubInfiniteScrollEnabled()
        val productToken = Token.generate<PRODUCT>()
        val treatmentResponse = GetBrandPageSDUIFilteredComponentsResponse(
            layoutComponents = LayoutComponents(components = listOf(tileComponent(productToken.id))),
            paginationData = PaginationData(
                pageNumber = 1L,
                pageSize = 60L,
                pageCount = 1L,
                totalResults = 1L,
            ),
            requestId = "feed-req",
            productTokens = listOf(productToken.id),
        )
        var compiledPageSize = 0
        every {
            brandPageFeedLayoutCompiler.getBrandPageFilteredComponents(any(), any(), any(), any())
        } answers {
            compiledPageSize = args[2] as Int
            treatmentResponse
        }

        val response = fetcher.getFilteredComponents(
            brandToken = brandToken,
            request = filteredComponentsRequest(pageSize = 100L),
        )

        assertThat(response.productTokens).containsExactly(productToken.id)
        assertThat(response.paginationData!!.pageSize).isEqualTo(60L)
        assertThat(compiledPageSize).isEqualTo(60)
        assertThat(warmupTasks).isEmpty()
        assertThat(trieServiceClient.requests).isEmpty()
    }

    @Test
    fun `treatment feed compile records the resolved page number and page size on the request`() {
        stubInfiniteScrollEnabled()
        val compiledRequests = mutableListOf<GetBrandPageSDUIFilteredComponentsRequest>()
        every {
            brandPageFeedLayoutCompiler.getBrandPageFilteredComponents(capture(compiledRequests), any(), any(), any())
        } returns GetBrandPageSDUIFilteredComponentsResponse()

        fetcher.getFilteredComponents(
            brandToken = brandToken,
            request = filteredComponentsRequest(pageNumber = 2L, pageSize = null),
        )
        fetcher.getFilteredComponents(brandToken = brandToken, request = filteredComponentsRequest(pageSize = 20L))

        assertThat(compiledRequests.map { it.paginationData }).containsExactly(
            RequestPaginationData(pageNumber = 2L, pageSize = 60L),
            RequestPaginationData(pageNumber = 1L, pageSize = 20L),
        )
    }

    @Test
    @Requirement("BPIS-2")
    fun `control filtered components keep using the producer graph when infinite scroll is off`() {
        val productToken = Token.generate<PRODUCT>()
        stubProductPipelineWithTiles(productToken)

        val response = fetcher.getFilteredComponents(
            brandToken = brandToken,
            request = filteredComponentsRequest(),
        )

        assertThat(response.productTokens).containsExactly(productToken.id)
        assertThat(response.paginationData!!.pageSize).isEqualTo(24L)
    }

    @Test
    @Requirement("BPIS-16")
    fun `throws not found for filtered components when setting is off`() {
        every { settings.get(any<SessionData>(), BRAND_PAGE_GRID_SDUI_ENABLED_260706) } returns false

        assertThatThrownBy {
            fetcher.getFilteredComponents(
                brandToken = brandToken,
                request = filteredComponentsRequest(),
            )
        }.isNotFound()
    }

    @Test
    fun `returns product tiles pagination and debug info from stubbed search and tile pipeline`() {
        val productToken1 = Token.generate<PRODUCT>()
        val productToken2 = Token.generate<PRODUCT>()
        val leanTiles = listOf(productToken1, productToken2).map { token ->
            LeanProductTile(product = LeanProductTile.LeanProduct(token = token.id))
        }

        searchBrandProductsClient.stubSearchReturningPagination(
            productTokens = listOf(productToken1, productToken2),
            pageNumber = 1L,
            pageSize = 24L,
            pageCount = 1L,
            totalResults = 2L,
            retrievalAndRankingDebugInfo = TEST_DEBUG_INFO,
            cachedRequestId = "cached-request-id",
        )
        every {
            tileService.fetchLeanProductTilesWithoutImpressionRecording(any(), any(), any(), any(), any(), any())
        } returns ProductTileServiceResults(productTiles = leanTiles, brands = mapOf())
        stubBuildProductTileComponents(
            listOf(
                tileComponent(productToken1.id),
                tileComponent(productToken2.id),
            ),
        )

        val response = fetcher.getFilteredComponents(
            brandToken = brandToken,
            request = filteredComponentsRequest(pageNumber = 1L, pageSize = 24L),
        )

        with(response) {
            assertThat(requestId).isNotBlank()
            assertThat(paginationData!!.pageNumber).isEqualTo(1L)
            assertThat(paginationData!!.pageSize).isEqualTo(24L)
            assertThat(paginationData!!.totalResults).isEqualTo(2L)
            assertThat(productTokens).containsExactly(productToken1.id, productToken2.id)
            assertThat(retrievalDebugInfoQueries).containsExactly(TEST_RETRIEVAL_QUERY)
            assertThat(pageFetchMode).isNull()
        }
    }

    @Test
    @Requirement("BPIS-19")
    fun `filtered components request for page 1 of a new query returns only that page`() {
        val productToken = Token.generate<PRODUCT>()
        searchBrandProductsClient.stubSearchReturningPagination(
            productTokens = listOf(productToken),
            pageNumber = 1L,
            pageSize = 24L,
            pageCount = 3L,
            totalResults = 70L,
        )
        every {
            tileService.fetchLeanProductTilesWithoutImpressionRecording(any(), any(), any(), any(), any())
        } returns ProductTileServiceResults(
            productTiles = listOf(LeanProductTile(product = LeanProductTile.LeanProduct(token = productToken.id))),
            brands = mapOf(),
        )
        stubBuildProductTileComponents(listOf(tileComponent(productToken.id)))

        val response = fetcher.getFilteredComponents(
            brandToken = brandToken,
            request = filteredComponentsRequest(pageNumber = 1L, pageSize = 24L, query = "new-query"),
        )

        assertThat(response.paginationData!!.pageNumber).isEqualTo(1L)
        assertThat(response.productTokens).containsExactly(productToken.id)
    }

    @Test
    fun `returns product tokens from rendered tiles not raw search results`() {
        val renderedProductToken = Token.generate<PRODUCT>()
        val droppedProductToken = Token.generate<PRODUCT>()
        searchBrandProductsClient.stubSearchReturningPagination(
            productTokens = listOf(renderedProductToken, droppedProductToken),
            pageNumber = 1L,
            pageSize = 24L,
            pageCount = 1L,
            totalResults = 2L,
        )
        every {
            tileService.fetchLeanProductTilesWithoutImpressionRecording(any(), any(), any(), any(), any())
        } returns ProductTileServiceResults(
            productTiles = listOf(
                LeanProductTile(product = LeanProductTile.LeanProduct(token = renderedProductToken.id)),
            ),
            brands = mapOf(),
        )
        stubBuildProductTileComponents(listOf(tileComponent(renderedProductToken.id)))

        val response = fetcher.getFilteredComponents(
            brandToken = brandToken,
            request = filteredComponentsRequest(),
        )

        assertThat(response.productTokens).containsExactly(renderedProductToken.id)
    }

    @Test
    fun `sends the same desktop and x-large columns when nav ux treatment setting is on`() {
        stubNavUxTreatment()

        val productToken = Token.generate<PRODUCT>()
        searchBrandProductsClient.stubSearchReturningPagination(
            productTokens = listOf(productToken),
            pageNumber = 1L,
            pageSize = 24L,
            pageCount = 1L,
            totalResults = 1L,
        )
        every {
            tileService.fetchLeanProductTilesWithoutImpressionRecording(any(), any(), any(), any(), any())
        } returns ProductTileServiceResults(
            productTiles = listOf(LeanProductTile(product = LeanProductTile.LeanProduct(token = productToken.id))),
            brands = mapOf(),
        )
        stubBuildProductTileComponents(listOf(tileComponent(productToken.id)))

        val response = fetcher.getFilteredComponents(
            brandToken = brandToken,
            request = filteredComponentsRequest(),
        )

        with(response.layoutComponents!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!) {
            assertThat(desktopAndAbove.map { it.componentWidth }).containsOnly(ComponentWidths.ONE_FIFTH.width)
            assertThat(xLargeAndAbove.map { it.componentWidth }).containsOnly(ComponentWidths.ONE_SIXTH.width)
        }
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(longs = [1, 2])
    fun `filtered control grid queues warm-up only for effective page one and returns before Search runs`(page: Long?) {
        trieServiceClient.failure = IOException("Search unavailable")
        searchBrandProductsClient.stubSearchReturningPagination(pageNumber = page ?: 1L, pageSize = 24L)
        stubEmptyProductPipeline()

        val response = fetcher.getFilteredComponents(
            brandToken = brandToken,
            request = GetBrandPageSDUIFilteredComponentsRequest(
                brandToken = brandToken.id,
                paginationData = page?.let { RequestPaginationData(pageNumber = it) },
            ),
        )

        assertThat(response.paginationData!!.pageNumber).isEqualTo(page ?: 1L)
        assertThat(trieServiceClient.requests).isEmpty()
        assertThat(warmupTasks).hasSize(if (page == null || page == 1L) 1 else 0)
        for (task in warmupTasks) {
            task.run()
        }
        assertThat(trieServiceClient.requests.map { it.pageNumber }).containsExactlyElementsOf(
            if (page == null || page == 1L) listOf(1L) else listOf(),
        )
    }

    @Test
    fun `returns pageSize from stubbed search pagination`() {
        searchBrandProductsClient.stubSearchReturningPagination(pageNumber = 1L, pageSize = 60L)
        stubEmptyProductPipeline()

        val response = fetcher.getFilteredComponents(
            brandToken = brandToken,
            request = filteredComponentsRequest(pageSize = 100L),
        )

        assertThat(response.paginationData!!.pageSize).isEqualTo(60L)
    }

    @Test
    fun `returns pageNumber from stubbed search when request paginationData is null`() {
        searchBrandProductsClient.stubSearchReturningPagination(pageNumber = 1L, pageSize = 24L)
        stubEmptyProductPipeline()

        val response = fetcher.getFilteredComponents(
            brandToken = brandToken,
            request = GetBrandPageSDUIFilteredComponentsRequest(
                brandToken = brandToken.id,
                paginationData = null,
            ),
        )

        assertThat(response.paginationData!!.pageNumber).isEqualTo(1L)
    }

    @Test
    fun `records landing impressions against brand page products`() {
        searchBrandProductsClient.stubSearchReturningPagination()
        stubEmptyProductPipeline()
        val containerData = captureProductContainerData(
            surface = GetBrandPageSDUIFilteredComponentsRequest.Surface.LANDING,
        )
        assertThat(containerData.productSurfaceContainer)
            .isEqualTo(ProductSurfaceContainer.BRAND_PAGE_PRODUCTS)
    }

    @Test
    fun `records search impressions against brand product search results`() {
        searchBrandProductsClient.stubSearchReturningPagination()
        stubEmptyProductPipeline()
        val containerData = captureProductContainerData(
            surface = GetBrandPageSDUIFilteredComponentsRequest.Surface.SEARCH,
        )
        assertThat(containerData.productSurfaceContainer)
            .isEqualTo(ProductSurfaceContainer.BRAND_PRODUCT_SEARCH_RESULTS_PRODUCTS)
    }

    @Test
    fun `throws bad request when pageSize is zero`() {
        assertThatThrownBy {
            fetcher.getFilteredComponents(
                brandToken = brandToken,
                request = filteredComponentsRequest(pageSize = 0L),
            )
        }.isBadRequest()
    }

    @Test
    fun `throws bad request when pageNumber is zero`() {
        assertThatThrownBy {
            fetcher.getFilteredComponents(
                brandToken = brandToken,
                request = filteredComponentsRequest(pageNumber = 0L),
            )
        }.isBadRequest("paginationData.pageNumber must be greater than 0")
    }

    @Test
    fun `renders full-width nav carousel first on the mobile landing screen`() {
        stubNavUxTreatment()
        val product1 = Token.generate<PRODUCT>()
        val product2 = Token.generate<PRODUCT>()
        stubProductPipelineWithTiles(product1, product2)

        val response = fetcher.getFilteredComponents(
            brandToken = brandToken,
            request = filteredComponentsRequest(
                clientSize = GetBrandPageSDUIRefinementsRequest.ClientSize.MOBILE,
                surface = GetBrandPageSDUIFilteredComponentsRequest.Surface.LANDING,
            ),
        )

        val layoutComponents = response.layoutComponents!!
        val components = layoutComponents.components
        assertThat(components.mapNotNull { it.tileWrapperComponent?.tile?.loggingData?.instanceIdentifier })
            .containsExactly(product1.id, product2.id)
        assertThat(components.count { it.carouselComponent != null }).isEqualTo(1)

        val configs = layoutComponents.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
        listOf(configs.mobileAndAbove, configs.tabletAndAbove, configs.desktopAndAbove, configs.xLargeAndAbove)
            .forEach { viewport ->
                val leading = viewport.first()
                assertThat(leading.componentWidth).isEqualTo(100f)
                assertThat(components[leading.componentIndex!!].carouselComponent).isNotNull()
                assertThat(viewport.drop(1)).allMatch { components[it.componentIndex!!].carouselComponent == null }
            }

        assertThat(response.productTokens).containsExactly(product1.id, product2.id)
    }

    @Test
    fun `omits the nav carousel when the nav ux treatment is off`() {
        assertNoCarousel(
            request = filteredComponentsRequest(
                clientSize = GetBrandPageSDUIRefinementsRequest.ClientSize.MOBILE,
                surface = GetBrandPageSDUIFilteredComponentsRequest.Surface.LANDING,
            ),
            navUxTreatment = false,
        )
    }

    @Test
    fun `omits the nav carousel when clientSize is DESKTOP`() {
        assertNoCarousel(
            filteredComponentsRequest(
                clientSize = GetBrandPageSDUIRefinementsRequest.ClientSize.DESKTOP,
                surface = GetBrandPageSDUIFilteredComponentsRequest.Surface.LANDING,
            ),
        )
    }

    @Test
    fun `omits the nav carousel when clientSize is unset`() {
        assertNoCarousel(
            filteredComponentsRequest(
                clientSize = null,
                surface = GetBrandPageSDUIFilteredComponentsRequest.Surface.LANDING,
            ),
        )
    }

    @Test
    fun `omits the nav carousel when pageNumber is not 1`() {
        assertNoCarousel(
            filteredComponentsRequest(
                pageNumber = 2L,
                clientSize = GetBrandPageSDUIRefinementsRequest.ClientSize.MOBILE,
                surface = GetBrandPageSDUIFilteredComponentsRequest.Surface.LANDING,
            ),
        )
    }

    @Test
    fun `omits the nav carousel when a query is present`() {
        assertNoCarousel(
            filteredComponentsRequest(
                clientSize = GetBrandPageSDUIRefinementsRequest.ClientSize.MOBILE,
                query = "candles",
                surface = GetBrandPageSDUIFilteredComponentsRequest.Surface.LANDING,
            ),
        )
    }

    @Test
    fun `omits the nav carousel when surface is unset`() {
        assertNoCarousel(filteredComponentsRequest(clientSize = GetBrandPageSDUIRefinementsRequest.ClientSize.MOBILE))
    }

    @Test
    fun `omits the nav carousel when surface is SURFACE_UNKNOWN`() {
        assertNoCarousel(
            filteredComponentsRequest(
                clientSize = GetBrandPageSDUIRefinementsRequest.ClientSize.MOBILE,
                surface = GetBrandPageSDUIFilteredComponentsRequest.Surface.SURFACE_UNKNOWN,
            ),
        )
    }

    @Test
    fun `omits the nav carousel when surface is CATEGORY_NAVIGATION`() {
        assertNoCarousel(
            filteredComponentsRequest(
                clientSize = GetBrandPageSDUIRefinementsRequest.ClientSize.MOBILE,
                surface = GetBrandPageSDUIFilteredComponentsRequest.Surface.CATEGORY_NAVIGATION,
            ),
        )
    }

    @Test
    fun `omits the nav carousel when surface is SEARCH`() {
        assertNoCarousel(
            filteredComponentsRequest(
                clientSize = GetBrandPageSDUIRefinementsRequest.ClientSize.MOBILE,
                surface = GetBrandPageSDUIFilteredComponentsRequest.Surface.SEARCH,
            ),
        )
    }

    @Test
    fun `omits the nav carousel on a featured tab of the mobile landing screen`() {
        assertNoCarousel(
            filteredComponentsRequest(
                clientSize = GetBrandPageSDUIRefinementsRequest.ClientSize.MOBILE,
                filterKeys = listOf("category:Bestsellers"),
                surface = GetBrandPageSDUIFilteredComponentsRequest.Surface.LANDING,
            ),
        )
    }

    @Test
    fun `renders the grid without a carousel when the navigation lookup fails`() {
        stubNavUxTreatment()
        every {
            brandPageNavigationFetcher.getNavigation(any(), any(), any(), any())
        } throws RuntimeException("nav lookup failed")
        val product = Token.generate<PRODUCT>()
        stubProductPipelineWithTiles(product)

        val response = fetcher.getFilteredComponents(
            brandToken = brandToken,
            request = filteredComponentsRequest(
                clientSize = GetBrandPageSDUIRefinementsRequest.ClientSize.MOBILE,
                surface = GetBrandPageSDUIFilteredComponentsRequest.Surface.LANDING,
            ),
        )

        val components = response.layoutComponents!!.components
        assertThat(components).allMatch { it.carouselComponent == null }
        assertThat(response.productTokens).containsExactly(product.id)
    }

    private fun stubInfiniteScrollEnabled() {
        val retailerSession = mockk<RetailerSessionData> {
            every { retailerToken } returns Token.generate<RETAILER>()
            every { brandOrEditAsBrandToken } returns null
        }
        every { sessionDataProvider.get() } returns retailerSession
        every { sessionDataProvider.getOrThrow() } returns retailerSession
        every { settings.get(retailerSession, BRAND_PAGE_GRID_SDUI_ENABLED_260706) } returns true
        every { settings.get(retailerSession, BRAND_PAGE_GRID_INFINITE_SCROLL_260827) } returns true
        every { settings.get(retailerSession, BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514) } returns false
    }

    private fun stubNavUxTreatment() {
        every { sessionData.retailerToken } returns Token.generate<RETAILER>()
        every {
            settings.get(any<RetailerSessionData>(), BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514)
        } returns true
        every {
            settings.get(any<RetailerSessionData>(), MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602)
        } returns false
        every {
            settings.get(any<RetailerSessionData>(), BRAND_PAGE_GRID_INFINITE_SCROLL_260827)
        } returns false
        every {
            settings.get(any<RetailerSessionData>(), ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001)
        } returns false
    }

    private fun assertNoCarousel(
        request: GetBrandPageSDUIFilteredComponentsRequest,
        navUxTreatment: Boolean = true,
    ) {
        if (navUxTreatment) {
            stubNavUxTreatment()
        }
        val product = Token.generate<PRODUCT>()
        stubProductPipelineWithTiles(product)

        val response = fetcher.getFilteredComponents(brandToken = brandToken, request = request)

        val components = response.layoutComponents!!.components
        assertThat(components).allMatch { it.carouselComponent == null }
        assertThat(components.mapNotNull { it.tileWrapperComponent?.tile?.loggingData?.instanceIdentifier })
            .containsExactly(product.id)
        assertThat(response.productTokens).containsExactly(product.id)
    }

    private fun stubProductPipelineWithTiles(vararg productTokens: Token<PRODUCT>) {
        searchBrandProductsClient.stubSearchReturningPagination(
            productTokens = productTokens.toList(),
            pageNumber = 1L,
            pageSize = 24L,
            pageCount = 1L,
            totalResults = productTokens.size.toLong(),
        )
        every {
            tileService.fetchLeanProductTilesWithoutImpressionRecording(any(), any(), any(), any(), any())
        } returns ProductTileServiceResults(
            productTiles = productTokens.map { LeanProductTile(product = LeanProductTile.LeanProduct(token = it.id)) },
            brands = mapOf(),
        )
        stubBuildProductTileComponents(productTokens.map { tileComponent(it.id) })
    }

    private fun stubRefinementsWithSortingPopoverPill() {
        val sortingPopoverPill = RefinementPill(
            fieldName = FilterSection.FieldName.SORTING,
            popover = RefinementPill.Popover(
                key = FilterSection.FieldName.SORTING.name,
                displayName = "Sort by Featured",
                state = RefinementPill.State.NOT_SELECTED,
                section = RefinementSection(
                    singleSelect = RefinementSection.SingleSelect(),
                    fieldName = FilterSection.FieldName.SORTING,
                    displayHeader = "Sort by",
                ),
            ),
        )
        val topShopPill = RefinementPill(
            toggle = RefinementPill.Toggle(key = "top_shop", displayName = "Top Shop"),
            fieldName = FilterSection.FieldName.TOP_SHOP,
        )
        every {
            brandPageRefinementsClient.getBrandPageRefinements(any(), any(), any(), any(), any())
        } returns BrandPageRefinementsClient.BrandPageRefinementsResponse(
            refinementContainer = RefinementContainer(
                refinementPills = listOf(sortingPopoverPill, topShopPill),
            ),
            totalProductsCount = 5L,
            formattedTotalProductsCount = "5",
            selectedKeyCount = 0,
        )
    }

    private fun captureProductContainerData(
        surface: GetBrandPageSDUIFilteredComponentsRequest.Surface,
    ): ComponentContainerData.ProductContainerData {
        val capturedContainerData = mutableListOf<List<ComponentContainerData>>()
        every {
            impressionsRecorder.storeImpressionRequest(
                request = any<GetBrandPageSDUIFilteredComponentsRequest>(),
                path = any(),
                requestId = any(),
                cachedRequestId = any(),
                componentContainerData = any(),
            )
        } answers {
            capturedContainerData.add(
                invocation.args.asSequence()
                    .mapNotNull { it as? List<*> }
                    .map { it.filterIsInstance<ComponentContainerData>() }
                    .first { it.isNotEmpty() },
            )
            ImpressionsRecorder.RecordedImpressionRequest(
                path = "/api/v3/layout/brand-page-filtered-components",
                requestId = "recorded-req",
                cachedRequestId = null,
            )
        }

        fetcher.getFilteredComponents(
            brandToken = brandToken,
            request = filteredComponentsRequest(surface = surface),
        )

        return capturedContainerData.single().single() as ComponentContainerData.ProductContainerData
    }

    private fun filteredComponentsRequest(
        pageNumber: Long = 1L,
        pageSize: Long? = 24L,
        clientSize: GetBrandPageSDUIRefinementsRequest.ClientSize? = null,
        query: String? = null,
        filterKeys: List<String> = listOf(),
        surface: GetBrandPageSDUIFilteredComponentsRequest.Surface? = null,
    ): GetBrandPageSDUIFilteredComponentsRequest {
        return GetBrandPageSDUIFilteredComponentsRequest(
            brandToken = brandToken.id,
            paginationData = RequestPaginationData(pageNumber = pageNumber, pageSize = pageSize),
            clientSize = clientSize,
            query = query,
            filterKeys = filterKeys,
            surface = surface,
        )
    }

    private fun stubEmptyProductPipeline() {
        every {
            tileService.fetchLeanProductTilesWithoutImpressionRecording(any(), any(), any(), any(), any())
        } returns ProductTileServiceResults(productTiles = listOf(), brands = mapOf())
        stubBuildProductTileComponents(listOf())
    }

    private fun stubBuildProductTileComponents(components: List<Component>) {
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
        } returns components
    }
}

private fun assertGridReturnsDuringBlockedWarmup(
    faireExecutors: FaireExecutors,
    actionScope: ActionScope,
    trieServiceClient: FakeBrandProductTypeaheadTrieServiceClient,
    setWarmupExecutor: (Executor) -> Unit,
    fetchGrid: () -> GetBrandPageSDUIFilteredComponentsResponse,
) {
    val entered = CountDownLatch(1)
    val release = CountDownLatch(1)
    val completed = CountDownLatch(1)
    val backgroundInScope = AtomicBoolean(true)
    val managedExecutor = BrandPageGridFilteredComponentsProducerModule.provideTrieWarmupExecutor(faireExecutors)
    setWarmupExecutor(
        Executor { task ->
            managedExecutor.execute {
                try {
                    task.run()
                } finally {
                    completed.countDown()
                }
            }
        },
    )
    trieServiceClient.beforePublish = {
        backgroundInScope.set(actionScope.inScope())
        entered.countDown()
        check(release.await(30, TimeUnit.SECONDS))
    }
    trieServiceClient.failure = IOException("Search unavailable after blocking")
    val callerExecutor = Executors.newSingleThreadExecutor()
    try {
        val grid = callerExecutor.submit<GetBrandPageSDUIFilteredComponentsResponse> {
            actionScope.create(mapOf()).inScope {
                check(actionScope.inScope())
                fetchGrid()
            }
        }

        assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue()
        assertThat(grid.get(10, TimeUnit.SECONDS).paginationData!!.pageNumber).isEqualTo(1L)
        assertThat(completed.count).isEqualTo(1L)
        assertThat(backgroundInScope.get()).isFalse()
        assertThat(trieServiceClient.requests.single().pageNumber).isEqualTo(1L)
    } finally {
        release.countDown()
        callerExecutor.shutdownNow()
    }
    assertThat(completed.await(10, TimeUnit.SECONDS)).isTrue()
}

private fun sortingMenuSection(response: GetBrandPageSDUIRefinementsResponse): RefinementSection {
    return response.menu!!.sections.single { it.fieldName == FilterSection.FieldName.SORTING }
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

private fun tileComponent(productToken: String): Component = Component(
    tileWrapperComponent = TileWrapperComponent(
        tile = Tile(loggingData = TileLoggingData(instanceIdentifier = productToken)),
    ),
)

private fun SearchBrandProductsClient.stubSearchReturningPagination(
    productTokens: List<Token<PRODUCT>> = listOf(),
    pageNumber: Long = 1L,
    pageSize: Long = 24L,
    pageCount: Long = 0L,
    totalResults: Long = 0L,
    retrievalAndRankingDebugInfo: RetrievalAndRankingDebugInfo? = null,
    cachedRequestId: String? = null,
) {
    every {
        this@stubSearchReturningPagination.searchBrandProducts(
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
        productTokens = productTokens,
        paginationData = ResponsePaginationData(
            pageNumber = pageNumber,
            pageSize = pageSize,
            pageCount = pageCount,
            totalResults = totalResults,
        ),
        requestId = null,
        settingsToAssignOnGridView = setOf(),
        retrievalAndRankingDebugInfo = retrievalAndRankingDebugInfo,
        cachedRequestId = cachedRequestId,
    )
}
