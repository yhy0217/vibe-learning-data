package com.faire.layout.brand_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.layout.CoreLayoutSetting.BRAND_PAGE_GRID_SDUI_ENABLED_260706
import com.faire.layout.LayoutBrandPageSettings.BRAND_PAGE_GRID_INFINITE_SCROLL_260827
import com.faire.layout.ProductTileServiceResults
import com.faire.layout.brand_page.BrandPageGridTileLoggingEvents
import com.faire.layout.brand_page.NewArrivalsWindowsDecision
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIProductTileFactory
import com.faire.layout.tiles.ProductTileComponentsBuilder
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.BrandPageSearchContext
import com.faire.proto.data.Component
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetBrandPageSDUIRefinementsRequest
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Tile
import com.faire.proto.data.Tile.ProductTileVariant
import com.faire.proto.data.TileLoggingData
import com.faire.proto.data.TileWrapperComponent
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.SearchBrandProductsClient
import com.faire.search.client.utils.ResponsePaginationData
import com.faire.search.settings.BrandPageNewTabDateSectionsXpSetting.BRAND_PAGE_NEW_TAB_DATE_SECTIONS_XP_261104
import com.faire.test.DefaultFaireTestModule
import com.faire.test.Requirement
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PAGE)
internal class ProductTileComponentsProducerTest {
    private val productTileComponentsBuilder = mockk<ProductTileComponentsBuilder>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()

    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(DefaultFaireTestModule())
            bind<ProductTileComponentsBuilder>().toInstance(productTileComponentsBuilder)
            bind<RenderableProductTileAdaptorResolver>().toInstance(renderableTileAdaptorResolver)
        }
    }

    @Inject
    private lateinit var producer: ProductTileComponentsProducer

    private val requestInformation = mockk<RequestInformation>()
    private val urlFactory = mockk<UrlFactory>()
    private val loggedOutSessionData = mockk<SessionData> { every { retailerToken } returns null }

    init {
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(any(), any())
        } returns null
    }

    @Test
    fun `derives start index is first page flag and forwards helper inputs`() {
        val productToken = Token.generate<PRODUCT>()
        val leanTiles = listOf(LeanProductTile(product = LeanProductTile.LeanProduct(token = productToken.id)))
        val brand = LeanProductTile.Brand(token = "b1")
        val productTileResults = ProductTileServiceResults(
            productTiles = leanTiles,
            brands = mapOf("b1" to brand),
        )
        val searchResponse = SearchBrandProductsClient.SearchBrandProductResponse(
            productTokens = listOf(productToken),
            paginationData = ResponsePaginationData(
                pageNumber = 3,
                pageSize = 24,
                pageCount = 5,
                totalResults = 100,
            ),
            requestId = "req-id",
            settingsToAssignOnGridView = setOf("grid_setting"),
        )
        val expectedComponents = listOf(tileComponent(productToken.id))

        every {
            productTileComponentsBuilder.getNumTilesRequiredForInteractivity(
                requestInformation = requestInformation,
            )
        } returns 12
        every {
            productTileComponentsBuilder.buildProductTileComponents(
                tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null),
                leanProductTiles = leanTiles,
                brandsByToken = mapOf("b1".toToken<BRAND>() to brand),
                numTilesRequiredForInteractivity = 12,
                settingsToAssignOnFirstProductView = setOf(
                    "grid_setting",
                    BRAND_PAGE_GRID_SDUI_ENABLED_260706.name,
                ),
                requestId = "req-id",
                urlFactory = urlFactory,
                container = ProductSurfaceContainer.BRAND_PAGE_PRODUCTS,
                startIndex = 48,
                isFirstPage = false,
                isImageCarouselEnabled = true,
                variant = ProductTileVariant.EVALUATE_TILE,
                productBatchViewEventName = BrandPageGridTileLoggingEvents.PRODUCTS_BATCH_VIEW,
            )
        } returns expectedComponents

        val result = producer.produces(
            productTileResults = productTileResults,
            searchResponse = searchResponse,
            isImageCarouselEnabled = true,
            pageNumber = 3L,
            pageSize = 24L,
            requestInformation = requestInformation,
            sessionData = loggedOutSessionData,
            urlFactory = urlFactory,
            requestId = "req-id",
            surface = GetBrandPageSDUIFilteredComponentsRequest.Surface.LANDING,
            clientSize = null,
            newArrivalsWindows = NewArrivalsWindowsDecision.NOT_ELIGIBLE,
            query = null,
            filterKeys = listOf(),
        )

        assertThat(result).isEqualTo(expectedComponents)
    }

    @Test
    fun `marks first page when page number is one`() {
        val productTileResults = ProductTileServiceResults(productTiles = listOf(), brands = mapOf())
        val searchResponse = SearchBrandProductsClient.SearchBrandProductResponse(
            productTokens = listOf(),
            paginationData = ResponsePaginationData(
                pageNumber = 1,
                pageSize = 24,
                pageCount = 1,
                totalResults = 0,
            ),
            requestId = "req-id",
        )
        val expectedComponents = listOf<Component>()

        every {
            productTileComponentsBuilder.getNumTilesRequiredForInteractivity(any())
        } returns 0
        every {
            productTileComponentsBuilder.buildProductTileComponents(
                tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null),
                leanProductTiles = listOf(),
                brandsByToken = mapOf(),
                numTilesRequiredForInteractivity = 0,
                settingsToAssignOnFirstProductView = setOf(BRAND_PAGE_GRID_SDUI_ENABLED_260706.name),
                requestId = "req-id",
                urlFactory = urlFactory,
                container = ProductSurfaceContainer.BRAND_PAGE_PRODUCTS,
                startIndex = 0,
                isFirstPage = true,
                isImageCarouselEnabled = false,
                variant = ProductTileVariant.EVALUATE_TILE,
                productBatchViewEventName = BrandPageGridTileLoggingEvents.PRODUCTS_BATCH_VIEW,
            )
        } returns expectedComponents

        val result = producer.produces(
            productTileResults = productTileResults,
            searchResponse = searchResponse,
            isImageCarouselEnabled = false,
            pageNumber = 1L,
            pageSize = 24L,
            requestInformation = requestInformation,
            sessionData = loggedOutSessionData,
            urlFactory = urlFactory,
            requestId = "req-id",
            surface = null,
            clientSize = null,
            newArrivalsWindows = NewArrivalsWindowsDecision.NOT_ELIGIBLE,
            query = null,
            filterKeys = listOf(),
        )

        assertThat(result).isEqualTo(expectedComponents)
    }

    @Test
    fun `adds the New tab XP to the first-tile settings, keeping the page offset for the builder`() {
        val xpDecision = NewArrivalsWindowsDecision.CONTROL
        val searchResponse = SearchBrandProductsClient.SearchBrandProductResponse(
            productTokens = listOf(),
            paginationData = ResponsePaginationData(pageNumber = 2, pageSize = 24, pageCount = 2, totalResults = 30),
            requestId = "req-id",
        )
        every { productTileComponentsBuilder.getNumTilesRequiredForInteractivity(any()) } returns 0
        every {
            productTileComponentsBuilder.buildProductTileComponents(
                tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null),
                leanProductTiles = listOf(),
                brandsByToken = mapOf(),
                numTilesRequiredForInteractivity = 0,
                settingsToAssignOnFirstProductView = setOf(
                    BRAND_PAGE_GRID_SDUI_ENABLED_260706.name,
                    BRAND_PAGE_NEW_TAB_DATE_SECTIONS_XP_261104.name,
                ),
                requestId = "req-id",
                urlFactory = urlFactory,
                container = ProductSurfaceContainer.BRAND_PAGE_PRODUCTS,
                startIndex = 24,
                isFirstPage = false,
                isImageCarouselEnabled = false,
                variant = ProductTileVariant.EVALUATE_TILE,
                productBatchViewEventName = BrandPageGridTileLoggingEvents.PRODUCTS_BATCH_VIEW,
            )
        } returns listOf()

        val result = producer.produces(
            productTileResults = ProductTileServiceResults(productTiles = listOf(), brands = mapOf()),
            searchResponse = searchResponse,
            isImageCarouselEnabled = false,
            pageNumber = 2L,
            pageSize = 24L,
            requestInformation = requestInformation,
            sessionData = loggedOutSessionData,
            urlFactory = urlFactory,
            requestId = "req-id",
            surface = GetBrandPageSDUIFilteredComponentsRequest.Surface.LANDING,
            clientSize = null,
            newArrivalsWindows = xpDecision,
            query = null,
            filterKeys = listOf(),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `forwards search surface container to helper`() {
        val productTileResults = ProductTileServiceResults(productTiles = listOf(), brands = mapOf())
        val searchResponse = SearchBrandProductsClient.SearchBrandProductResponse(
            productTokens = listOf(),
            paginationData = ResponsePaginationData(
                pageNumber = 1,
                pageSize = 24,
                pageCount = 1,
                totalResults = 0,
            ),
            requestId = "req-id",
        )
        val expectedComponents = listOf<Component>()

        every {
            productTileComponentsBuilder.getNumTilesRequiredForInteractivity(any())
        } returns 0
        every {
            productTileComponentsBuilder.buildProductTileComponents(
                tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null),
                leanProductTiles = listOf(),
                brandsByToken = mapOf(),
                numTilesRequiredForInteractivity = 0,
                settingsToAssignOnFirstProductView = setOf(BRAND_PAGE_GRID_SDUI_ENABLED_260706.name),
                requestId = "req-id",
                urlFactory = urlFactory,
                container = ProductSurfaceContainer.BRAND_PRODUCT_SEARCH_RESULTS_PRODUCTS,
                startIndex = 0,
                isFirstPage = true,
                isImageCarouselEnabled = false,
                variant = ProductTileVariant.EVALUATE_TILE,
                productBatchViewEventName = BrandPageGridTileLoggingEvents.PRODUCTS_BATCH_VIEW,
            )
        } returns expectedComponents

        val result = producer.produces(
            productTileResults = productTileResults,
            searchResponse = searchResponse,
            isImageCarouselEnabled = false,
            pageNumber = 1L,
            pageSize = 24L,
            requestInformation = requestInformation,
            sessionData = loggedOutSessionData,
            urlFactory = urlFactory,
            requestId = "req-id",
            surface = GetBrandPageSDUIFilteredComponentsRequest.Surface.SEARCH,
            clientSize = null,
            newArrivalsWindows = NewArrivalsWindowsDecision.NOT_ELIGIBLE,
            query = null,
            filterKeys = listOf(),
        )

        assertThat(result).isEqualTo(expectedComponents)
    }

    @Test
    @Requirement("BPIS-24")
    fun `assigns infinite scroll on the 60th tile`() {
        val tiles = List(60) { tileComponent("p${it + 1}") }
        val productTileResults = ProductTileServiceResults(productTiles = listOf(), brands = mapOf())
        val searchResponse = SearchBrandProductsClient.SearchBrandProductResponse(
            productTokens = listOf(),
            paginationData = ResponsePaginationData(
                pageNumber = 1,
                pageSize = 60,
                pageCount = 1,
                totalResults = 60,
            ),
            requestId = "req-id",
        )

        every {
            productTileComponentsBuilder.getNumTilesRequiredForInteractivity(any())
        } returns 0
        every {
            productTileComponentsBuilder.buildProductTileComponents(
                tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null),
                leanProductTiles = listOf(),
                brandsByToken = mapOf(),
                numTilesRequiredForInteractivity = 0,
                settingsToAssignOnFirstProductView = setOf(BRAND_PAGE_GRID_SDUI_ENABLED_260706.name),
                requestId = "req-id",
                urlFactory = urlFactory,
                container = ProductSurfaceContainer.BRAND_PAGE_PRODUCTS,
                startIndex = 0,
                isFirstPage = true,
                isImageCarouselEnabled = false,
                variant = ProductTileVariant.EVALUATE_TILE,
                productBatchViewEventName = BrandPageGridTileLoggingEvents.PRODUCTS_BATCH_VIEW,
            )
        } returns tiles

        val result = producer.produces(
            productTileResults = productTileResults,
            searchResponse = searchResponse,
            isImageCarouselEnabled = false,
            pageNumber = 1L,
            pageSize = 60L,
            requestInformation = requestInformation,
            sessionData = loggedOutSessionData,
            urlFactory = urlFactory,
            requestId = "req-id",
            surface = GetBrandPageSDUIFilteredComponentsRequest.Surface.LANDING,
            clientSize = null,
            newArrivalsWindows = NewArrivalsWindowsDecision.NOT_ELIGIBLE,
            query = null,
            filterKeys = listOf(),
        )

        assertThat(result.dropLast(1).flatMap { it.onView }).isEmpty()
        assertThat(result.last().onView).containsExactly(
            Action(
                assignSetting = AssignSettingAction(
                    settingName = BRAND_PAGE_GRID_INFINITE_SCROLL_260827.name,
                ),
            ),
        )
    }

    @Test
    @Requirement("BPIS-24")
    fun `assigns infinite scroll on the 20th tile on mobile web`() {
        val tiles = List(20) { tileComponent("p${it + 1}") }
        val productTileResults = ProductTileServiceResults(productTiles = listOf(), brands = mapOf())
        val searchResponse = SearchBrandProductsClient.SearchBrandProductResponse(
            productTokens = listOf(),
            paginationData = ResponsePaginationData(
                pageNumber = 1,
                pageSize = 20,
                pageCount = 3,
                totalResults = 60,
            ),
            requestId = "req-id",
        )

        every { requestInformation.isMobileApp } returns false
        every {
            productTileComponentsBuilder.getNumTilesRequiredForInteractivity(any())
        } returns 0
        every {
            productTileComponentsBuilder.buildProductTileComponents(
                tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null),
                leanProductTiles = listOf(),
                brandsByToken = mapOf(),
                numTilesRequiredForInteractivity = 0,
                settingsToAssignOnFirstProductView = setOf(BRAND_PAGE_GRID_SDUI_ENABLED_260706.name),
                requestId = "req-id",
                urlFactory = urlFactory,
                container = ProductSurfaceContainer.BRAND_PAGE_PRODUCTS,
                startIndex = 0,
                isFirstPage = true,
                isImageCarouselEnabled = false,
                variant = ProductTileVariant.EVALUATE_TILE,
                productBatchViewEventName = BrandPageGridTileLoggingEvents.PRODUCTS_BATCH_VIEW,
            )
        } returns tiles

        val result = producer.produces(
            productTileResults = productTileResults,
            searchResponse = searchResponse,
            isImageCarouselEnabled = false,
            pageNumber = 1L,
            pageSize = 20L,
            requestInformation = requestInformation,
            sessionData = loggedOutSessionData,
            urlFactory = urlFactory,
            requestId = "req-id",
            surface = GetBrandPageSDUIFilteredComponentsRequest.Surface.LANDING,
            clientSize = GetBrandPageSDUIRefinementsRequest.ClientSize.MOBILE,
            newArrivalsWindows = NewArrivalsWindowsDecision.NOT_ELIGIBLE,
            query = null,
            filterKeys = listOf(),
        )

        assertThat(result.dropLast(1).flatMap { it.onView }).isEmpty()
        assertThat(result.last().onView).containsExactly(
            Action(
                assignSetting = AssignSettingAction(
                    settingName = BRAND_PAGE_GRID_INFINITE_SCROLL_260827.name,
                ),
            ),
        )
    }

    @Test
    fun `forwards the renderable tile adaptor when the retailer is in the evaluate treatment`() {
        val retailerSessionData = FakeRetailerSessionData(retailerToken = Token.generate<RETAILER>())
        val adaptor = mockk<LoggedInRenderableProductTileAdaptor>()
        val productTileResults = ProductTileServiceResults(productTiles = listOf(), brands = mapOf())
        val searchResponse = SearchBrandProductsClient.SearchBrandProductResponse(
            productTokens = listOf(),
            paginationData = ResponsePaginationData(
                pageNumber = 1,
                pageSize = 24,
                pageCount = 1,
                totalResults = 0,
            ),
            requestId = "req-id",
        )

        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = retailerSessionData,
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
            )
        } returns adaptor
        every {
            productTileComponentsBuilder.getNumTilesRequiredForInteractivity(any())
        } returns 0
        every {
            productTileComponentsBuilder.buildProductTileComponents(
                tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = adaptor),
                leanProductTiles = listOf(),
                brandsByToken = mapOf(),
                numTilesRequiredForInteractivity = 0,
                settingsToAssignOnFirstProductView = setOf(BRAND_PAGE_GRID_SDUI_ENABLED_260706.name),
                requestId = "req-id",
                urlFactory = urlFactory,
                container = ProductSurfaceContainer.BRAND_PAGE_PRODUCTS,
                startIndex = 0,
                isFirstPage = true,
                isImageCarouselEnabled = false,
                variant = ProductTileVariant.EVALUATE_TILE,
                productBatchViewEventName = BrandPageGridTileLoggingEvents.PRODUCTS_BATCH_VIEW,
            )
        } returns listOf(tileComponent("renderable-product"))

        val components = producer.produces(
            productTileResults = productTileResults,
            searchResponse = searchResponse,
            isImageCarouselEnabled = false,
            pageNumber = 1L,
            pageSize = 24L,
            requestInformation = requestInformation,
            sessionData = retailerSessionData,
            urlFactory = urlFactory,
            requestId = "req-id",
            surface = GetBrandPageSDUIFilteredComponentsRequest.Surface.LANDING,
            clientSize = null,
            newArrivalsWindows = NewArrivalsWindowsDecision.NOT_ELIGIBLE,
            query = null,
            filterKeys = listOf(),
        )

        assertThat(components.map { it.tileWrapperComponent!!.tile!!.loggingData!!.instanceIdentifier })
            .containsExactly("renderable-product")
    }

    @Test
    fun `links tiles to the PDP with the brand page search when a query is present`() {
        assertThat(primaryNavigationContextFor(query = "candles", filterKeys = listOf("category:Home Decor")))
            .isEqualTo(
                SDUIProductTileFactory.PdpReferenceContext(
                    referenceRequestId = "req-id",
                    brandPageSearchContext = BrandPageSearchContext(
                        query = "candles",
                        filterKeys = listOf("category:Home Decor"),
                    ),
                ),
            )
    }

    @Test
    fun `links tiles without a brand page search when there is no query`() {
        assertThat(primaryNavigationContextFor(query = null, filterKeys = listOf("category:Home Decor"))).isNull()
    }

    private fun primaryNavigationContextFor(
        query: String?,
        filterKeys: List<String>,
    ): SDUIProductTileFactory.PdpReferenceContext? {
        val contexts = mutableListOf<SDUIProductTileFactory.PdpReferenceContext?>()
        every { productTileComponentsBuilder.getNumTilesRequiredForInteractivity(any()) } returns 0
        every {
            productTileComponentsBuilder.buildProductTileComponents(
                tileRendering = any(),
                leanProductTiles = any(),
                brandsByToken = any(),
                numTilesRequiredForInteractivity = any(),
                settingsToAssignOnFirstProductView = any(),
                requestId = any(),
                urlFactory = any(),
                container = any(),
                startIndex = any(),
                isFirstPage = any(),
                isImageCarouselEnabled = any(),
                variant = any(),
                productBatchViewEventName = any(),
                componentName = any(),
                impressionPath = any(),
                primaryNavigationContext = captureNullable(contexts),
            )
        } returns listOf()

        producer.produces(
            productTileResults = ProductTileServiceResults(productTiles = listOf(), brands = mapOf()),
            searchResponse = SearchBrandProductsClient.SearchBrandProductResponse(
                productTokens = listOf(),
                paginationData = ResponsePaginationData(pageNumber = 1, pageSize = 24, pageCount = 1, totalResults = 0),
                requestId = "req-id",
            ),
            isImageCarouselEnabled = false,
            pageNumber = 1L,
            pageSize = 24L,
            requestInformation = requestInformation,
            sessionData = loggedOutSessionData,
            urlFactory = urlFactory,
            requestId = "req-id",
            surface = GetBrandPageSDUIFilteredComponentsRequest.Surface.SEARCH,
            clientSize = null,
            newArrivalsWindows = NewArrivalsWindowsDecision.NOT_ELIGIBLE,
            query = query,
            filterKeys = filterKeys,
        )

        return contexts.single()
    }

    private fun tileComponent(productToken: String): Component {
        return Component(
            tileWrapperComponent = TileWrapperComponent(
                tile = Tile(loggingData = TileLoggingData(instanceIdentifier = productToken)),
            ),
        )
    }
}
