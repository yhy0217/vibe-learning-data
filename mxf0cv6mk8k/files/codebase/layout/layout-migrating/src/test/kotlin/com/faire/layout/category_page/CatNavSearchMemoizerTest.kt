package com.faire.layout.category_page

import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.DataFetchIdentifiers
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.BrandsCatNavClient
import com.faire.search.BrandsCatNavClient.BrandsCatNavResponse
import com.faire.search.ProductsCatNavClient
import com.faire.search.ProductsCatNavClient.ProductsCatNavResponse
import com.faire.search.client.utils.RequestPaginationData
import com.faire.search.filters.SupportedCatNavFilterKey
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import misk.scope.ActionScope
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val PATH_IDENTIFIER = "home_decor"
private val RETAILER_TOKEN = "r_test".toToken<RETAILER>()
private val PAGE_ONE = RequestPaginationData(pageNumber = 1L, pageSize = 60L)
private val PAGE_TWO = RequestPaginationData(pageNumber = 2L, pageSize = 60L)
private val PRODUCT_CONTAINER_DEFINITION = ProductContainerDefinition()
private val DATA_FETCH_IDENTIFIERS = DataFetchIdentifiers(
    rootDataFetchId = "layout-request-id",
    serviceDataFetchId = "layout-service-id",
)

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CatNavSearchMemoizerTest {
    private val productsCatNavClient = mockk<ProductsCatNavClient>()
    private val brandsCatNavClient = mockk<BrandsCatNavClient>()
    private val actionScope = mockk<ActionScope> { every { inScope() } returns true }
    private val memo = CatNavSearchMemo()
    private val memoizer = CatNavSearchMemoizer(
        productsCatNavClient = productsCatNavClient,
        brandsCatNavClient = brandsCatNavClient,
        actionScope = actionScope,
        actionScopedMemo = mockk<ActionScoped<CatNavSearchMemo>> { every { get() } returns memo },
    )

    @Test
    fun `identical product searches in one scope call search once and share the response`() {
        val response = mockk<ProductsCatNavResponse>()
        every {
            productsCatNavClient.search(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns response

        val first = searchProducts(paginationData = PAGE_ONE, filterKeys = listOf(filterKey("sorting:price_low")))
        val second = searchProducts(paginationData = PAGE_ONE, filterKeys = listOf(filterKey("sorting:price_low")))

        assertThat(first).isSameAs(response)
        assertThat(second).isSameAs(response)
        verify(exactly = 1) {
            productsCatNavClient.search(
                categoryPathIdentifier = PATH_IDENTIFIER,
                retailerToken = RETAILER_TOKEN,
                paginationData = PAGE_ONE,
                filterKeys = any(),
                includeAdResults = true,
                returnRetrievalAndRankingDebugInfo = false,
                returnSettingsToAssignOnGridView = true,
                productContainerDefinition = PRODUCT_CONTAINER_DEFINITION,
            )
        }
    }

    @Test
    fun `product searches with different arguments are not shared`() {
        every {
            productsCatNavClient.search(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers { mockk() }

        val pageOne = searchProducts(paginationData = PAGE_ONE, filterKeys = listOf())
        val pageTwo = searchProducts(paginationData = PAGE_TWO, filterKeys = listOf())
        val filtered = searchProducts(paginationData = PAGE_ONE, filterKeys = listOf(filterKey("sorting:price_low")))

        assertThat(listOf(pageOne, pageTwo, filtered).toSet()).hasSize(3)
        verify(exactly = 3) {
            productsCatNavClient.search(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        }
    }

    @Test
    fun `product searches with different productContainerDefinition are not shared`() {
        every {
            productsCatNavClient.search(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers { mockk() }

        val gridContainer = ProductContainerDefinition(
            productSurfaceContainer = ProductSurfaceContainer.CATEGORY_PRODUCT_RESULTS_PRODUCTS,
        )
        val carouselContainer = ProductContainerDefinition(
            productSurfaceContainer = ProductSurfaceContainer.CATEGORY_PRODUCT_RESULTS_APPAREL_NEW_PRODUCTS_CAROUSEL,
        )

        val first = searchProducts(
            paginationData = PAGE_ONE,
            filterKeys = listOf(),
            productContainerDefinition = gridContainer,
        )
        val second = searchProducts(
            paginationData = PAGE_ONE,
            filterKeys = listOf(),
            productContainerDefinition = carouselContainer,
        )

        assertThat(first).isNotSameAs(second)
        verify(exactly = 2) {
            productsCatNavClient.search(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        }
    }

    @Test
    fun `identical brand searches in one scope call search once`() {
        val response = mockk<BrandsCatNavResponse>()
        every { brandsCatNavClient.search(any(), any(), any(), any(), any()) } returns response

        val first = searchBrands(paginationData = PAGE_ONE)
        val second = searchBrands(paginationData = PAGE_ONE)
        val pageTwo = searchBrands(paginationData = PAGE_TWO)

        assertThat(first).isSameAs(response)
        assertThat(second).isSameAs(response)
        assertThat(pageTwo).isSameAs(response)
        verify(exactly = 1) { brandsCatNavClient.search(PATH_IDENTIFIER, RETAILER_TOKEN, PAGE_ONE, listOf(), null) }
        verify(exactly = 1) { brandsCatNavClient.search(PATH_IDENTIFIER, RETAILER_TOKEN, PAGE_TWO, listOf(), null) }
    }

    @Test
    fun `data fetch identifiers are not part of the key, so the first caller's identifiers are sent`() {
        val response = mockk<BrandsCatNavResponse>()
        every { brandsCatNavClient.search(any(), any(), any(), any(), any()) } returns response

        val withIdentifiers = searchBrands(paginationData = PAGE_ONE, dataFetchIdentifiers = DATA_FETCH_IDENTIFIERS)
        val withoutIdentifiers = searchBrands(paginationData = PAGE_ONE)

        assertThat(withIdentifiers).isSameAs(response)
        assertThat(withoutIdentifiers).isSameAs(response)
        verify(exactly = 1) { brandsCatNavClient.search(any(), any(), any(), any(), any()) }
        verify {
            brandsCatNavClient.search(PATH_IDENTIFIER, RETAILER_TOKEN, PAGE_ONE, listOf(), DATA_FETCH_IDENTIFIERS)
        }
    }

    @Test
    fun `searches outside an action scope always call the client`() {
        every { actionScope.inScope() } returns false
        every { brandsCatNavClient.search(any(), any(), any(), any(), any()) } answers { mockk() }

        searchBrands(paginationData = PAGE_ONE)
        searchBrands(paginationData = PAGE_ONE)

        verify(exactly = 2) { brandsCatNavClient.search(PATH_IDENTIFIER, RETAILER_TOKEN, PAGE_ONE, listOf(), null) }
    }

    @Test
    fun `a failed search is retried on the next call instead of being cached`() {
        val response = mockk<BrandsCatNavResponse>()
        every { brandsCatNavClient.search(any(), any(), any(), any(), any()) } throws
            IllegalStateException("search unavailable") andThen response

        val firstAttempt = runCatching { searchBrands(paginationData = PAGE_ONE) }
        val secondAttempt = searchBrands(paginationData = PAGE_ONE)

        assertThat(firstAttempt.exceptionOrNull()).isInstanceOf(IllegalStateException::class.java)
        assertThat(secondAttempt).isSameAs(response)
    }

    private fun searchProducts(
        paginationData: RequestPaginationData,
        filterKeys: List<SupportedCatNavFilterKey>,
        productContainerDefinition: ProductContainerDefinition = PRODUCT_CONTAINER_DEFINITION,
    ): ProductsCatNavResponse = memoizer.searchProducts(
        categoryPathIdentifier = PATH_IDENTIFIER,
        retailerToken = RETAILER_TOKEN,
        paginationData = paginationData,
        filterKeys = filterKeys,
        includeAdResults = true,
        returnRetrievalAndRankingDebugInfo = false,
        returnSettingsToAssignOnGridView = true,
        productContainerDefinition = productContainerDefinition,
    )

    private fun searchBrands(
        paginationData: RequestPaginationData,
        dataFetchIdentifiers: DataFetchIdentifiers? = null,
    ): BrandsCatNavResponse = memoizer.searchBrands(
        categoryPathIdentifier = PATH_IDENTIFIER,
        retailerToken = RETAILER_TOKEN,
        paginationData = paginationData,
        filterKeys = listOf(),
        dataFetchIdentifiers = dataFetchIdentifiers,
    )

    private fun filterKey(key: String): SupportedCatNavFilterKey =
        mockk<SupportedCatNavFilterKey.SortingFilterkey> { every { filterKey } returns key }
}
