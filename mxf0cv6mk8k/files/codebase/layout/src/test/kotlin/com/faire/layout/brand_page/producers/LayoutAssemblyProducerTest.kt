package com.faire.layout.brand_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.layout.ProductTileServiceResults
import com.faire.layout.brand_page.BrandPageGridPageTemplates
import com.faire.layout.brand_page.producers.NavCarouselProducer.NavCarousel
import com.faire.layout.brand_page.producers.RenderedGridTilesProducer.RenderedGridTiles
import com.faire.layout.server_driven_ui_converters.utils.testSDUITextSiblingDualWriter
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.Action
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.Component
import com.faire.proto.data.FilterablePaginatedSection
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest.Surface
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.RetrievalAndRankingDebugInfo
import com.faire.proto.data.RetrievalDebugInfo
import com.faire.proto.data.RetrievalQuery
import com.faire.proto.data.Tile
import com.faire.proto.data.TileLoggingData
import com.faire.proto.data.TileWrapperComponent
import com.faire.search.SearchBrandProductsClient
import com.faire.search.client.utils.ResponsePaginationData
import com.faire.search.filters.SearchFilterKeys
import com.faire.settings.Settings
import com.faire.test.Requirement
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val BRAND_TOKEN = Token.generate<BRAND>()
private val ON_DEMAND = FilterablePaginatedSection.PageFetchMode(
    onDemand = FilterablePaginatedSection.PageFetchMode.OnDemand(
        onButtonPressAction = listOf(
            Action(
                logEvent = LoggingAction(
                    eventName = "brand_page-show_more_products-click",
                    parameters = listOf(BRAND_TOKEN.id),
                ),
            ),
        ),
    ),
)
private val AUTOMATIC = FilterablePaginatedSection.PageFetchMode(
    automatic = FilterablePaginatedSection.PageFetchMode.Automatic(),
)

@TagProductArea(ProductArea.BRAND_PAGE)
internal class LayoutAssemblyProducerTest {
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)
    private val sessionData = mockk<RetailerSessionData>()
    private val producer = LayoutAssemblyProducer(
        stringTranslator = stringTranslator,
        headerCommunityComponentResolver = mockk { every { shouldUseHeaderCommunityComponent(any()) } returns false },
        settings = mockk<Settings> {
            every { get(sessionData, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103) } returns false
        },
        sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
    )
    private val requestInformation = mockk<RequestInformation> {
        every { isMobileApp } returns false
        every { isIosApp } returns false
        every { isAndroidApp } returns false
    }

    @Test
    fun `composes response and passes through impression data`() {
        val tile = LeanProductTile(product = LeanProductTile.LeanProduct(token = "p1"))
        val brand = LeanProductTile.Brand()
        val query = RetrievalQuery(namedQuery = "brand_page_query")
        val tileComponents = listOf(tileComponent("p1"))
        val renderedGridTiles = RenderedGridTiles(
            renderedTiles = listOf(tile),
            renderedProductTokens = listOf("p1"),
        )
        val productTileResults = ProductTileServiceResults(
            productTiles = listOf(tile),
            brands = mapOf("b1" to brand),
        )
        val searchResponse = SearchBrandProductsClient.SearchBrandProductResponse(
            productTokens = listOf(),
            paginationData = ResponsePaginationData(
                pageNumber = 1,
                pageSize = 24,
                pageCount = 1,
                totalResults = 1,
            ),
            requestId = "req-id",
            retrievalAndRankingDebugInfo = RetrievalAndRankingDebugInfo(
                retrievalDebugInfo = RetrievalDebugInfo(queries = listOf(query)),
            ),
            cachedRequestId = "cached-id",
        )

        val bundle = producer.produces(
            tileComponents = tileComponents,
            renderedGridTiles = renderedGridTiles,
            productTileResults = productTileResults,
            searchResponse = searchResponse,
            pageTemplates = BrandPageGridPageTemplates(),
            pageNumber = 1L,
            pageSize = 24L,
            requestId = "req-id",
            filterKeys = listOf("top_shop"),
            query = "candles",
            requestInformation = requestInformation,
            sessionData = sessionData,
            surface = null,
            brandToken = BRAND_TOKEN,
            resultsHeader = null,
            navCarouselResult = Result.success(NavCarousel(component = null)),
            isInfiniteScrollEnabled = false,
        )

        with(bundle.response) {
            assertThat(requestId).isEqualTo("req-id")
            assertThat(productTokens).containsExactly("p1")
            assertThat(paginationData!!.totalResults).isEqualTo(1L)
            assertThat(retrievalDebugInfoQueries).containsExactly(query)
            assertThat(showFilters).isTrue()
            assertThat(layoutComponents!!.components).hasSize(1)
            assertThat(layoutComponents!!.components.single().headerComponent).isNull()
            assertThat(pageFetchMode).isNull()
        }
        with(bundle) {
            assertThat(cachedRequestId).isEqualTo("cached-id")
            assertThat(renderedTiles).containsExactly(tile)
            assertThat(brandsByToken).containsKey("b1")
            assertThat(pageSize).isEqualTo(24L)
        }
    }

    @Test
    fun `prepends results header when provided`() {
        val headerComponent = Component(
            headerComponent = HeaderComponent(),
            loggingData = com.faire.proto.data.ComponentLoggingData(componentName = "brand_page_results_header"),
        )
        val tile = LeanProductTile(product = LeanProductTile.LeanProduct(token = "p1"))
        val tileComponents = listOf(tileComponent("p1"))
        val renderedGridTiles = RenderedGridTiles(
            renderedTiles = listOf(tile),
            renderedProductTokens = listOf("p1"),
        )
        val productTileResults = ProductTileServiceResults(
            productTiles = listOf(tile),
            brands = mapOf(),
        )
        val searchResponse = SearchBrandProductsClient.SearchBrandProductResponse(
            productTokens = listOf(),
            paginationData = ResponsePaginationData(
                pageNumber = 1,
                pageSize = 24,
                pageCount = 1,
                totalResults = 1,
            ),
            requestId = "req-id",
            cachedRequestId = null,
        )

        val bundle = producer.produces(
            tileComponents = tileComponents,
            renderedGridTiles = renderedGridTiles,
            productTileResults = productTileResults,
            searchResponse = searchResponse,
            pageTemplates = BrandPageGridPageTemplates(),
            pageNumber = 1L,
            pageSize = 24L,
            requestId = "req-id",
            filterKeys = listOf(),
            query = "candles",
            requestInformation = requestInformation,
            sessionData = sessionData,
            surface = null,
            brandToken = BRAND_TOKEN,
            resultsHeader = headerComponent,
            navCarouselResult = Result.success(NavCarousel(component = null)),
            isInfiniteScrollEnabled = false,
        )

        with(bundle.response.layoutComponents!!.components) {
            assertThat(this).hasSize(2)
            assertThat(first().loggingData!!.componentName).isEqualTo("brand_page_results_header")
            assertThat(last().tileWrapperComponent).isNotNull()
        }
    }

    @Test
    fun `assembles a no-results header component when the grid has zero total results`() {
        every {
            stringTranslator.get("layout.server_driven_ui.empty_filter_component.title")
        } returns "No results available"

        val renderedGridTiles = RenderedGridTiles(
            renderedTiles = listOf(),
            renderedProductTokens = listOf(),
        )
        val productTileResults = ProductTileServiceResults(
            productTiles = listOf(),
            brands = mapOf(),
        )
        val searchResponse = SearchBrandProductsClient.SearchBrandProductResponse(
            productTokens = listOf(),
            paginationData = ResponsePaginationData(
                pageNumber = 1,
                pageSize = 24,
                pageCount = 0,
                totalResults = 0,
            ),
            requestId = "req-id",
            cachedRequestId = null,
        )

        val bundle = producer.produces(
            tileComponents = listOf(),
            renderedGridTiles = renderedGridTiles,
            productTileResults = productTileResults,
            searchResponse = searchResponse,
            pageTemplates = BrandPageGridPageTemplates(),
            pageNumber = 1L,
            pageSize = 24L,
            requestId = "req-id",
            filterKeys = listOf(),
            query = null,
            requestInformation = requestInformation,
            sessionData = sessionData,
            surface = null,
            brandToken = BRAND_TOKEN,
            resultsHeader = null,
            navCarouselResult = Result.success(NavCarousel(component = null)),
            isInfiniteScrollEnabled = false,
        )

        val component = bundle.response.layoutComponents!!.components.single()
        assertThat(component.loggingData!!.componentName).isEqualTo("NO_RESULTS_HEADER_COMPONENT")
        assertThat(bundle.response.showFilters).isFalse()
    }

    @Test
    fun `sets on-demand pageFetchMode for iOS landing`() {
        every { requestInformation.isIosApp } returns true

        val bundle = assembleFeaturedTab(isNavUxTreatment = false, surface = Surface.LANDING)

        assertThat(bundle.response.pageFetchMode).isEqualTo(ON_DEMAND)
    }

    @Test
    fun `leaves pageFetchMode unset for iOS when surface is null`() {
        every { requestInformation.isIosApp } returns true

        val bundle = assembleFeaturedTab(isNavUxTreatment = false)

        assertThat(bundle.response.pageFetchMode).isNull()
    }

    @Test
    fun `sets automatic pageFetchMode for android search`() {
        every { requestInformation.isAndroidApp } returns true

        val bundle = assembleFeaturedTab(isNavUxTreatment = false, surface = Surface.SEARCH)

        assertThat(bundle.response.pageFetchMode).isEqualTo(AUTOMATIC)
    }

    @Test
    fun `sets automatic pageFetchMode for iOS search`() {
        every { requestInformation.isIosApp } returns true

        val bundle = assembleFeaturedTab(isNavUxTreatment = false, surface = Surface.SEARCH)

        assertThat(bundle.response.pageFetchMode).isEqualTo(AUTOMATIC)
    }

    @Test
    fun `hides filters for control featured tab`() {
        val bundle = assembleFeaturedTab(isNavUxTreatment = false)

        assertThat(bundle.response.showFilters).isFalse()
    }

    @Test
    fun `shows filters for treatment featured tab`() {
        val bundle = assembleFeaturedTab(isNavUxTreatment = true)

        assertThat(bundle.response.showFilters).isTrue()
    }

    @Test
    fun `prepends full-width nav carousel layout config when carousel is present`() {
        val tileComponents = listOf(tileComponent("p1"))
        val navCarousel = Component(carouselComponent = CarouselComponent())

        val bundle = producer.produces(
            tileComponents = tileComponents,
            renderedGridTiles = RenderedGridTiles(
                renderedTiles = listOf(LeanProductTile(product = LeanProductTile.LeanProduct(token = "p1"))),
                renderedProductTokens = listOf("p1"),
            ),
            productTileResults = ProductTileServiceResults(
                productTiles = listOf(LeanProductTile(product = LeanProductTile.LeanProduct(token = "p1"))),
                brands = mapOf(),
            ),
            searchResponse = SearchBrandProductsClient.SearchBrandProductResponse(
                productTokens = listOf(),
                paginationData = ResponsePaginationData(
                    pageNumber = 1,
                    pageSize = 24,
                    pageCount = 1,
                    totalResults = 1,
                ),
                requestId = "req-id",
                cachedRequestId = null,
            ),
            pageTemplates = BrandPageGridPageTemplates(),
            pageNumber = 1L,
            pageSize = 24L,
            requestId = "req-id",
            filterKeys = listOf(),
            query = null,
            requestInformation = requestInformation,
            sessionData = sessionData,
            surface = null,
            brandToken = BRAND_TOKEN,
            resultsHeader = null,
            navCarouselResult = Result.success(NavCarousel(component = navCarousel)),
            isInfiniteScrollEnabled = false,
        )

        val layoutComponents = bundle.response.layoutComponents!!
        assertThat(layoutComponents.components).hasSize(2)
        assertThat(layoutComponents.components.last().carouselComponent).isNotNull()
        val configs = layoutComponents.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
        listOf(configs.mobileAndAbove, configs.tabletAndAbove, configs.desktopAndAbove, configs.xLargeAndAbove)
            .forEach { viewport ->
                assertThat(viewport.first().componentWidth).isEqualTo(100f)
                assertThat(viewport.first().componentIndex).isEqualTo(1)
            }
        assertThat(bundle.response.productTokens).containsExactly("p1")
    }

    @Test
    fun `omits nav carousel when nav producer fails`() {
        val tileComponents = listOf(tileComponent("p1"))

        val bundle = producer.produces(
            tileComponents = tileComponents,
            renderedGridTiles = RenderedGridTiles(
                renderedTiles = listOf(LeanProductTile(product = LeanProductTile.LeanProduct(token = "p1"))),
                renderedProductTokens = listOf("p1"),
            ),
            productTileResults = ProductTileServiceResults(
                productTiles = listOf(LeanProductTile(product = LeanProductTile.LeanProduct(token = "p1"))),
                brands = mapOf(),
            ),
            searchResponse = SearchBrandProductsClient.SearchBrandProductResponse(
                productTokens = listOf(),
                paginationData = ResponsePaginationData(
                    pageNumber = 1,
                    pageSize = 24,
                    pageCount = 1,
                    totalResults = 1,
                ),
                requestId = "req-id",
                cachedRequestId = null,
            ),
            pageTemplates = BrandPageGridPageTemplates(),
            pageNumber = 1L,
            pageSize = 24L,
            requestId = "req-id",
            filterKeys = listOf(),
            query = null,
            requestInformation = requestInformation,
            sessionData = sessionData,
            surface = null,
            brandToken = BRAND_TOKEN,
            resultsHeader = null,
            navCarouselResult = Result.failure(RuntimeException("nav lookup failed")),
            isInfiniteScrollEnabled = false,
        )

        assertThat(bundle.response.layoutComponents!!.components).allMatch { it.carouselComponent == null }
        assertThat(bundle.response.productTokens).containsExactly("p1")
    }

    @Test
    @Requirement("BPIS-25")
    fun `sets automatic pageFetchMode for web when infinite scroll is enabled`() {
        val bundle = assembleFeaturedTab(isNavUxTreatment = false, isInfiniteScrollEnabled = true)

        assertThat(bundle.response.pageFetchMode).isEqualTo(AUTOMATIC)
    }

    @Test
    @Requirement("BPIS-26")
    fun `infinite scroll does not change first-page tiles or filters`() {
        val bundle = assembleFeaturedTab(isNavUxTreatment = false, isInfiniteScrollEnabled = true)

        assertThat(bundle.response.layoutComponents!!.components).hasSize(1)
        assertThat(bundle.response.layoutComponents!!.components.single().tileWrapperComponent).isNotNull()
        assertThat(bundle.response.productTokens).containsExactly("p1")
        assertThat(bundle.response.paginationData!!.pageNumber).isEqualTo(1L)
    }

    private fun assembleFeaturedTab(
        isNavUxTreatment: Boolean,
        surface: Surface? = null,
        isInfiniteScrollEnabled: Boolean = false,
    ): LayoutAssemblyProducer.BrandPageGridFilteredComponentsBundle {
        val tile = LeanProductTile(product = LeanProductTile.LeanProduct(token = "p1"))
        return producer.produces(
            tileComponents = listOf(tileComponent("p1")),
            renderedGridTiles = RenderedGridTiles(
                renderedTiles = listOf(tile),
                renderedProductTokens = listOf("p1"),
            ),
            productTileResults = ProductTileServiceResults(
                productTiles = listOf(tile),
                brands = mapOf(),
            ),
            searchResponse = SearchBrandProductsClient.SearchBrandProductResponse(
                productTokens = listOf(),
                paginationData = ResponsePaginationData(
                    pageNumber = 1,
                    pageSize = 24,
                    pageCount = 1,
                    totalResults = 1,
                ),
                requestId = "req-id",
                cachedRequestId = null,
            ),
            pageTemplates = BrandPageGridPageTemplates(isNavUxTreatment = isNavUxTreatment),
            pageNumber = 1L,
            pageSize = 24L,
            requestId = "req-id",
            filterKeys = listOf(SearchFilterKeys.BESTSELLERS_KEY),
            query = null,
            requestInformation = requestInformation,
            sessionData = sessionData,
            surface = surface,
            brandToken = BRAND_TOKEN,
            resultsHeader = null,
            navCarouselResult = Result.success(NavCarousel(component = null)),
            isInfiniteScrollEnabled = isInfiniteScrollEnabled,
        )
    }

    private fun tileComponent(productToken: String): Component {
        return Component(
            tileWrapperComponent = TileWrapperComponent(
                tile = Tile(loggingData = TileLoggingData(instanceIdentifier = productToken)),
            ),
        )
    }
}
