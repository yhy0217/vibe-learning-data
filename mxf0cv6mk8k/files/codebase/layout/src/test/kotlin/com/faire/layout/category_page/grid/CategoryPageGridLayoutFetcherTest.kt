package com.faire.layout.category_page.grid

import com.faire.category.CategoryTree
import com.faire.category.navigation.NavigationTreeService
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.inject.ActionScoper
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionDataProvider
import com.faire.enrichment.products.annotations.ColorFilterKeys
import com.faire.layout.category_page.CategoryPageGridRequestNormalizer
import com.faire.layout_compiler.LayoutActionScopedLayoutCompilerContextProvider
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.GetSDUIFilteredComponentsRequest
import com.faire.proto.data.GetSDUIFilteredComponentsResponse
import com.faire.proto.data.LayoutComponents
import com.faire.proto.data.PageIdentifier
import com.faire.proto.data.PaginationData
import com.faire.proto.data.ProductFirstCatNavRequest
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.SearchBrandsCatNavRequest
import com.faire.search.BrandsCatNavClient
import com.faire.search.ProductsCatNavClient
import com.faire.search.client.utils.ResponsePaginationData
import com.faire.search.filters.SearchFilterKeys
import com.google.inject.Key
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.Optional

private const val NAVIGATION_PATH = "Home Decor"
private const val COMPILER_PAGE_SIZE = 60
private const val MAKER_MINIMUM_KEY = "maker_minimum:100"
private const val COLOR_KEY = "${SearchFilterKeys.COLOR_ATTRIBUTE_FILTER_KEY_PREFIX}blue"
private const val LEGACY_DEFAULT_PAGE_SIZE = 36L
private const val WEB_CONTAINER_NAME = "marketplace_maker_grid"
private const val CACHED_REQUEST_ID = "cached-request-id"

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CategoryPageGridLayoutFetcherTest {
    private val productGridCompiler = mockk<CatNavProductGridLayoutCompiler>()
    private val brandGridCompiler = mockk<CatNavBrandGridLayoutCompiler>()
    private val gridRequestNormalizer = mockk<CategoryPageGridRequestNormalizer>()
    private val catNavSearcher = mockk<CategoryPageCatNavSearcher>()
    private val navigationTree = mockk<CategoryTree>()
    private val navigationTreeService = mockk<NavigationTreeService>(relaxed = true) {
        every { getTree() } returns navigationTree
    }
    private val requestInformation = mockk<RequestInformation> { every { isMobileApp } returns false }
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>> {
        every { getIfInScope() } returns requestInformation
    }
    private val sessionDataProvider = mockk<SessionDataProvider> {
        every { get() } returns GridFixtures.RETAILER_SESSION_DATA
    }
    private var seedData: Map<Key<*>, Any?> = mapOf()
    private var compiledRequestId: String? = null
    private val actionScoper = mockk<ActionScoper> {
        every { executeWithOverridingData<GetSDUIFilteredComponentsResponse>(any(), any()) } answers {
            seedData = firstArg()
            secondArg<() -> GetSDUIFilteredComponentsResponse>().invoke()
        }
    }
    private val searchPagination = ResponsePaginationData(
        pageNumber = 2L,
        pageSize = COMPILER_PAGE_SIZE.toLong(),
        pageCount = 5L,
        totalResults = 290L,
    )
    private val productsResponse = mockk<ProductsCatNavClient.ProductsCatNavResponse> {
        every { paginationData } returns searchPagination
        every { requestId } returns null
        every { cachedRequestId } returns CACHED_REQUEST_ID
    }
    private val brandsResponse = mockk<BrandsCatNavClient.BrandsCatNavResponse> {
        every { paginationData } returns searchPagination
        every { requestId } returns null
    }
    private val compiledComponents = LayoutComponents()
    private val compilerContext = mockk<LayoutCompilerContext> {
        every { setCatalogPagination(any(), any(), any(), any(), any()) } returns this
    }
    private val compilerContextProvider = mockk<LayoutActionScopedLayoutCompilerContextProvider> {
        every { get() } returns compilerContext
    }

    private val fetcher = CategoryPageGridLayoutFetcher(
        productGridCompiler = productGridCompiler,
        brandGridCompiler = brandGridCompiler,
        gridRequestNormalizer = gridRequestNormalizer,
        catNavSearcher = catNavSearcher,
        navigationTreeService = navigationTreeService,
        actionScopedRequestInformation = actionScopedRequestInformation,
        sessionDataProvider = sessionDataProvider,
        actionScoper = actionScoper,
        compilerContextProvider = compilerContextProvider,
    )

    @BeforeEach
    fun setUp() {
        every { gridRequestNormalizer.normalize(any(), navigationTree) } returns CategoryPageLayoutRequest(
            pathIdentifier = GridFixtures.PRODUCT_CATEGORY,
            filterKeys = listOf(MAKER_MINIMUM_KEY, COLOR_KEY),
        )
        listOf(productGridCompiler, brandGridCompiler).forEach { compiler ->
            every {
                compiler.getPageSize(
                    categoryPathIdentifier = GridFixtures.PRODUCT_CATEGORY,
                    isMobileApp = false,
                    sessionData = GridFixtures.RETAILER_SESSION_DATA,
                )
            } returns COMPILER_PAGE_SIZE
        }
        every { productGridCompiler.getSDUIFilteredComponents(any(), any(), any(), any(), any(), any()) } answers {
            compiledResponse(requestId = arg(5))
        }
        every { brandGridCompiler.getSDUIFilteredComponents(any(), any(), any(), any(), any(), any()) } answers {
            compiledResponse(requestId = arg(5))
        }
        givenSearchInput(isBrandBased = false)
        every { catNavSearcher.searchProducts(any(), any(), any()) } returns productsResponse
        every { catNavSearcher.searchBrands(any(), any(), any()) } returns brandsResponse
    }

    @Test
    fun `compiles with the request id the product search returned`() {
        every { productsResponse.requestId } returns GridFixtures.SEARCH_REQUEST_ID

        fetcher.getFilteredComponents(request())

        assertThat(compiledRequestId).isEqualTo(GridFixtures.SEARCH_REQUEST_ID)
    }

    @Test
    fun `compiles with the request id the brand search returned`() {
        givenSearchInput(isBrandBased = true)
        every { brandsResponse.requestId } returns GridFixtures.SEARCH_REQUEST_ID

        fetcher.getFilteredComponents(request())

        assertThat(compiledRequestId).isEqualTo(GridFixtures.SEARCH_REQUEST_ID)
    }

    @Test
    fun `compiles the legacy product catnav request and returns the search pagination`() {
        val response = fetcher.getFilteredComponents(request())

        verify(exactly = 0) { brandGridCompiler.getSDUIFilteredComponents(any(), any(), any(), any(), any(), any()) }
        verify {
            productGridCompiler.getSDUIFilteredComponents(
                identifier = GridFixtures.PRODUCT_CATEGORY,
                request = ProductFirstCatNavRequest(
                    category = GridFixtures.PRODUCT_CATEGORY,
                    paginationData = PaginationData(pageNumber = 2L, pageSize = LEGACY_DEFAULT_PAGE_SIZE),
                    containerName = WEB_CONTAINER_NAME,
                    filterKeys = listOf(MAKER_MINIMUM_KEY, COLOR_KEY),
                    returnRetrievalAndRankingDebugInfo = false,
                    returnOnlyNewProducts = false,
                ),
                pageNumber = 2,
                pageSize = COMPILER_PAGE_SIZE,
                totalResults = 290,
                requestId = any(),
            )
        }
        verify {
            catNavSearcher.resolveInput(
                categoryPathIdentifier = GridFixtures.PRODUCT_CATEGORY,
                filterKeys = listOf(MAKER_MINIMUM_KEY, COLOR_KEY),
                pageNumber = 2L,
                returnDebugInfo = false,
                navigationTree = navigationTree,
            )
        }
        verify {
            catNavSearcher.searchProducts(
                searchInput = searchInput(isBrandBased = false),
                pageSize = COMPILER_PAGE_SIZE.toLong(),
                requestId = compiledRequestId,
            )
        }
        assertThat(compiledRequestId).isNotBlank()
        assertThat(response).isEqualTo(
            GetSDUIFilteredComponentsResponse(
                layoutComponents = compiledComponents,
                paginationData = searchPagination.toPaginationData(),
            ),
        )
    }

    @Test
    fun `brand based categories compile the legacy brand catnav request`() {
        givenSearchInput(isBrandBased = true)

        fetcher.getFilteredComponents(request())

        verify {
            brandGridCompiler.getSDUIFilteredComponents(
                identifier = GridFixtures.PRODUCT_CATEGORY,
                request = SearchBrandsCatNavRequest(
                    navigationPathIdentifier = GridFixtures.PRODUCT_CATEGORY,
                    paginationData = PaginationData(pageNumber = 2L, pageSize = LEGACY_DEFAULT_PAGE_SIZE),
                    filterKeys = listOf(MAKER_MINIMUM_KEY, COLOR_KEY),
                    retailerToken = GridFixtures.RETAILER_TOKEN.id,
                ),
                pageNumber = 2,
                pageSize = COMPILER_PAGE_SIZE,
                totalResults = 290,
                requestId = any(),
            )
        }
    }

    @Test
    fun `compiles with the product search pagination and cached request id on the context`() {
        fetcher.getFilteredComponents(request())

        verify {
            compilerContext.setCatalogPagination(
                pageNumber = 2L,
                pageSize = COMPILER_PAGE_SIZE.toLong(),
                totalResults = 290L,
                pageCount = 5L,
                cachedRequestId = CACHED_REQUEST_ID,
            )
        }
    }

    @Test
    fun `brand based categories compile without a cached request id`() {
        givenSearchInput(isBrandBased = true)

        fetcher.getFilteredComponents(request())

        verify { compilerContext.setCatalogPagination(any(), any(), any(), any(), cachedRequestId = null) }
    }

    @Test
    fun `compiles in a fresh compiler context seeded with only the color filter keys`() {
        fetcher.getFilteredComponents(request())

        assertThat(seedData.values)
            .containsExactlyInAnyOrder(Optional.of(ColorFilterKeys(listOf(COLOR_KEY))), compilerContext)
    }

    @Test
    fun `brand based categories take their pagination from the brands search`() {
        givenSearchInput(isBrandBased = true)

        fetcher.getFilteredComponents(request())

        verify {
            catNavSearcher.searchBrands(
                searchInput = searchInput(isBrandBased = true),
                pageSize = COMPILER_PAGE_SIZE.toLong(),
                requestId = any(),
            )
        }
        verify(exactly = 0) { catNavSearcher.searchProducts(any(), any(), any()) }
        verify { brandGridCompiler.getSDUIFilteredComponents(any(), any(), any(), any(), any(), any()) }
        verify(exactly = 0) { productGridCompiler.getSDUIFilteredComponents(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `returns an empty response without compiling when the request has no category`() {
        every { gridRequestNormalizer.normalize(any(), navigationTree) } returns null

        assertThat(fetcher.getFilteredComponents(request())).isEqualTo(GetSDUIFilteredComponentsResponse())
        verify(exactly = 0) { productGridCompiler.getSDUIFilteredComponents(any(), any(), any(), any(), any(), any()) }
        verify(exactly = 0) { brandGridCompiler.getSDUIFilteredComponents(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `returns an empty response without compiling when there is no search input`() {
        every { catNavSearcher.resolveInput(any(), any(), any(), any(), any()) } returns null

        assertThat(fetcher.getFilteredComponents(request())).isEqualTo(GetSDUIFilteredComponentsResponse())
        verify(exactly = 0) { productGridCompiler.getSDUIFilteredComponents(any(), any(), any(), any(), any(), any()) }
        verify(exactly = 0) { brandGridCompiler.getSDUIFilteredComponents(any(), any(), any(), any(), any(), any()) }
    }

    private fun compiledResponse(requestId: String?): GetSDUIFilteredComponentsResponse {
        compiledRequestId = requestId
        return GetSDUIFilteredComponentsResponse(
            layoutComponents = compiledComponents,
            paginationData = PaginationData(pageCount = 0L),
        )
    }

    private fun givenSearchInput(isBrandBased: Boolean) {
        every { catNavSearcher.resolveInput(any(), any(), any(), any(), navigationTree) } returns searchInput(isBrandBased)
    }

    private fun searchInput(isBrandBased: Boolean): CategoryPageCatNavSearchInput = GridFixtures.searchInput(
        filterKeys = listOf(MAKER_MINIMUM_KEY, COLOR_KEY),
        pageNumber = 2L,
        isBrandBased = isBrandBased,
    )

    private fun request(): GetSDUIFilteredComponentsRequest = GetSDUIFilteredComponentsRequest(
        pageIdentifier = PageIdentifier(
            categoryPage = PageIdentifier.CategoryPageIdentifier(navigationPath = NAVIGATION_PATH),
        ),
        filterKeys = listOf(MAKER_MINIMUM_KEY, COLOR_KEY),
        paginationData = RequestPaginationData(pageNumber = 2L),
    )
}
