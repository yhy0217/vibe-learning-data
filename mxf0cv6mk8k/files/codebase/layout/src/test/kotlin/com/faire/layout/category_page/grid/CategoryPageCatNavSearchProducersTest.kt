package com.faire.layout.category_page.grid

import com.faire.category.CategoryTree
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.category_page.CatNavSearchMemoizer
import com.faire.layout.category_page.CategoryPageGridHelper
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.Category
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.PaginationData
import com.faire.proto.data.ProductFirstCatNavRequest
import com.faire.proto.data.RetrievalAndRankingDebugInfo
import com.faire.proto.data.RetrievalDebugInfo
import com.faire.proto.data.RetrievalQuery
import com.faire.proto.data.SearchBrandsCatNavRequest
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.BrandsCatNavClient
import com.faire.search.ProductsCatNavClient
import com.faire.search.filters.SupportedCatNavFilterKey
import com.faire.search.filters.SupportedCatNavFilterKeyFactory
import com.squareup.wire.Message
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.search.client.utils.RequestPaginationData as SearchRequestPaginationData

private const val CATEGORY_PATH_IDENTIFIER = "home_decor"
private const val FILTER_KEY = "maker_minimum:100"
private const val PAGE_SIZE = 60L
private const val LAYOUT_REQUEST_ID = "layout-request-id"

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CategoryPageCatNavSearchProducersTest {
    private val retailerToken = "r_test".toToken<RETAILER>()
    private val navigationTree = mockk<CategoryTree>()
    private val categoryPageGridHelper = mockk<CategoryPageGridHelper>()
    private val supportedCatNavFilterKeyFactory = mockk<SupportedCatNavFilterKeyFactory>()
    private val catNavSearchMemoizer = mockk<CatNavSearchMemoizer>()
    private val supportedFilterKey = mockk<SupportedCatNavFilterKey>()
    private val productsResponse = mockk<ProductsCatNavClient.ProductsCatNavResponse>()
    private val brandsResponse = mockk<BrandsCatNavClient.BrandsCatNavResponse>()
    private val debugQuery = RetrievalQuery()
    private val searchContext = UnimplementedLayoutCompilerContext().setRequestId(LAYOUT_REQUEST_ID)

    private val catNavSearcher = CategoryPageCatNavSearcher(
        catNavSearchMemoizer = catNavSearchMemoizer,
        supportedCatNavFilterKeyFactory = supportedCatNavFilterKeyFactory,
        categoryPageGridHelper = categoryPageGridHelper,
    )
    private val searchInputProducer = CategoryPageCatNavSearchInputProducer(catNavSearcher = catNavSearcher)
    private val productsProducer = CategoryPageProductsCatNavSearchProducer(catNavSearcher = catNavSearcher)
    private val brandsProducer = CategoryPageBrandsCatNavSearchProducer(catNavSearcher = catNavSearcher)

    @BeforeEach
    fun setUp() {
        every { categoryPageGridHelper.getRetailerToken() } returns retailerToken
        every { supportedCatNavFilterKeyFactory.getSupportedCatNavFilterKey(FILTER_KEY) } returns supportedFilterKey
        every { productsResponse.retrievalAndRankingDebugInfo } returns RetrievalAndRankingDebugInfo(
            retrievalDebugInfo = RetrievalDebugInfo(queries = listOf(debugQuery)),
        )
        every {
            catNavSearchMemoizer.searchProducts(any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns productsResponse
        every { catNavSearchMemoizer.searchBrands(any(), any(), any(), any(), any()) } returns brandsResponse
        givenCategory(isProductBased = true)
    }

    @Test
    fun `there is no search input without a retailer session`() {
        every { categoryPageGridHelper.getRetailerToken() } returns null

        assertThat(searchInputProducer.produces(newContext(newRequest()))).isNull()
    }

    @Test
    fun `search input is resolved from the compiled request`() {
        val searchInput = searchInputProducer.produces(
            newContext(newRequest(filterKeys = listOf(FILTER_KEY), returnDebugInfo = true)),
        )

        assertThat(searchInput).isEqualTo(
            CategoryPageCatNavSearchInput(
                categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
                retailerToken = retailerToken,
                filterKeys = listOf(FILTER_KEY),
                pageNumber = 1L,
                returnDebugInfo = true,
                isBrandBased = false,
            ),
        )
    }

    @Test
    fun `search input is resolved from the compiled brand request`() {
        givenCategory(isProductBased = false)
        val request = SearchBrandsCatNavRequest(
            navigationPathIdentifier = CATEGORY_PATH_IDENTIFIER,
            paginationData = PaginationData(pageNumber = 3L, pageSize = 7L),
            filterKeys = listOf(FILTER_KEY),
            retailerToken = retailerToken.id,
        )

        assertThat(searchInputProducer.produces(newContext(request))).isEqualTo(
            CategoryPageCatNavSearchInput(
                categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
                retailerToken = retailerToken,
                filterKeys = listOf(FILTER_KEY),
                pageNumber = 3L,
                returnDebugInfo = false,
                isBrandBased = true,
            ),
        )
    }

    @Test
    fun `search input is null without a navigation path`() {
        assertThat(searchInputProducer.produces(newContext(ProductFirstCatNavRequest()))).isNull()
    }

    @Test
    fun `search input is null for another request type`() {
        val context = newContext(CategoryPageLayoutRequest(pathIdentifier = CATEGORY_PATH_IDENTIFIER))

        assertThat(searchInputProducer.produces(context)).isNull()
    }

    @Test
    fun `search input is brand based when the category is not product based`() {
        givenCategory(isProductBased = false)

        assertThat(searchInputProducer.produces(newContext(newRequest()))!!.isBrandBased).isTrue()
    }

    @Test
    fun `search input is brand based when the category is unknown`() {
        every { navigationTree.findCategoryByPathIdentifier(CATEGORY_PATH_IDENTIFIER, any()) } returns null

        assertThat(searchInputProducer.produces(newContext(newRequest()))!!.isBrandBased).isTrue()
    }

    @Test
    fun `products search uses legacy arguments for page 1 and the compiler request id as root`() {
        val response = productsProducer.produces(searchContext, resolveSearchInput(newRequest()), PAGE_SIZE)

        assertThat(response).isSameAs(productsResponse)
        verifyProductsSearch(pageNumber = 1L, filterKeys = listOf(), returnDebugInfo = false)
    }

    @Test
    fun `products search uses the requested page number and ignores the requested page size`() {
        val request = newRequest(paginationData = PaginationData(pageNumber = 2L, pageSize = 7L))

        productsProducer.produces(searchContext, resolveSearchInput(request), PAGE_SIZE)

        verifyProductsSearch(pageNumber = 2L, filterKeys = listOf(), returnDebugInfo = false)
    }

    @Test
    fun `products search translates the filter keys`() {
        productsProducer.produces(
            searchContext,
            resolveSearchInput(newRequest(filterKeys = listOf(FILTER_KEY))),
            PAGE_SIZE,
        )

        verifyProductsSearch(pageNumber = 1L, filterKeys = listOf(supportedFilterKey), returnDebugInfo = false)
    }

    @Test
    fun `products search forwards the debug flag`() {
        productsProducer.produces(searchContext, resolveSearchInput(newRequest(returnDebugInfo = true)), PAGE_SIZE)

        verifyProductsSearch(pageNumber = 1L, filterKeys = listOf(), returnDebugInfo = true)
    }

    @Test
    fun `products search adds its debug queries to the context`() {
        productsProducer.produces(searchContext, resolveSearchInput(newRequest()), PAGE_SIZE)

        assertThat(searchContext.retrievalDebugInfoQueries).containsExactly(debugQuery)
    }

    @Test
    fun `products search is skipped for a brand based category`() {
        givenCategory(isProductBased = false)

        assertThat(productsProducer.produces(searchContext, resolveSearchInput(newRequest()), PAGE_SIZE)).isNull()
        verify(exactly = 0) {
            catNavSearchMemoizer.searchProducts(any(), any(), any(), any(), any(), any(), any(), any(), any())
        }
    }

    @Test
    fun `products search is skipped without a search input`() {
        assertThat(productsProducer.produces(searchContext, null, PAGE_SIZE)).isNull()
        verify(exactly = 0) {
            catNavSearchMemoizer.searchProducts(any(), any(), any(), any(), any(), any(), any(), any(), any())
        }
    }

    @Test
    fun `brands search uses legacy arguments with raw filter keys and the compiler request id as root`() {
        givenCategory(isProductBased = false)
        val request = SearchBrandsCatNavRequest(
            navigationPathIdentifier = CATEGORY_PATH_IDENTIFIER,
            paginationData = PaginationData(pageNumber = 3L, pageSize = 7L),
            filterKeys = listOf(FILTER_KEY),
            retailerToken = retailerToken.id,
        )

        val response = brandsProducer.produces(searchContext, resolveSearchInput(request), PAGE_SIZE)

        assertThat(response).isSameAs(brandsResponse)
        verify {
            catNavSearchMemoizer.searchBrands(
                categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
                retailerToken = retailerToken,
                paginationData = SearchRequestPaginationData(pageNumber = 3L, pageSize = PAGE_SIZE),
                filterKeys = listOf(FILTER_KEY),
                dataFetchIdentifiers = match { it.rootDataFetchId == LAYOUT_REQUEST_ID },
            )
        }
    }

    @Test
    fun `brands search is skipped for a product based category`() {
        assertThat(brandsProducer.produces(searchContext, resolveSearchInput(newRequest()), PAGE_SIZE)).isNull()
        verify(exactly = 0) { catNavSearchMemoizer.searchBrands(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `brands search is skipped without a search input`() {
        assertThat(brandsProducer.produces(searchContext, null, PAGE_SIZE)).isNull()
        verify(exactly = 0) { catNavSearchMemoizer.searchBrands(any(), any(), any(), any(), any()) }
    }

    private fun givenCategory(isProductBased: Boolean) {
        every {
            navigationTree.findCategoryByPathIdentifier(CATEGORY_PATH_IDENTIFIER, any())
        } returns Category(isProductBased = isProductBased)
    }

    private fun verifyProductsSearch(
        pageNumber: Long,
        filterKeys: List<SupportedCatNavFilterKey>,
        returnDebugInfo: Boolean,
    ) {
        verify {
            catNavSearchMemoizer.searchProducts(
                categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
                retailerToken = retailerToken,
                paginationData = SearchRequestPaginationData(pageNumber = pageNumber, pageSize = PAGE_SIZE),
                filterKeys = filterKeys,
                includeAdResults = true,
                returnRetrievalAndRankingDebugInfo = returnDebugInfo,
                returnSettingsToAssignOnGridView = true,
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.CATEGORY_PRODUCT_RESULTS_PRODUCTS,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
                dataFetchIdentifiers = match { it.rootDataFetchId == LAYOUT_REQUEST_ID },
            )
        }
    }

    private fun resolveSearchInput(request: Message<*, *>): CategoryPageCatNavSearchInput? =
        searchInputProducer.produces(newContext(request))

    private fun newRequest(
        filterKeys: List<String> = listOf(),
        paginationData: PaginationData? = null,
        returnDebugInfo: Boolean? = null,
    ): ProductFirstCatNavRequest = ProductFirstCatNavRequest(
        category = CATEGORY_PATH_IDENTIFIER,
        filterKeys = filterKeys,
        paginationData = paginationData,
        returnRetrievalAndRankingDebugInfo = returnDebugInfo,
    )

    private fun newContext(request: Message<*, *>): LayoutCompilerContext {
        val tree = navigationTree
        return object : UnimplementedLayoutCompilerContext() {
            override val navigationTree: CategoryTree = tree
        }.setRequest(request)
    }
}
