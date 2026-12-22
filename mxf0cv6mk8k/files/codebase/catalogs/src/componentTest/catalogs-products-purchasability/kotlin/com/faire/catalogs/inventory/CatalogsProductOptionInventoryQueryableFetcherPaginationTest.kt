package com.faire.catalogs.inventory

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.api.ProductOptionInventoryQueryableFetcher
import com.faire.catalogs.inventory.service.CatalogsProductOptionInventoryQueryableFetcher
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.product.ProductBuilder
import com.faire.proto.data.GetOptionInventoriesRequest.FilterBy
import com.faire.proto.data.GetOptionInventoriesRequest.SortBy
import com.faire.proto.data.RequestFilters.BooleanFilter
import com.faire.proto.data.SortOrder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object CatalogsProductOptionInventoryQueryableFetcherPaginationTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

/**
 * Component test for [CatalogsProductOptionInventoryQueryableFetcher]'s pagination tie-breaker.
 *
 * The fetcher sorts options by a user-selected column (name, SKU, etc.). Without a deterministic
 * tie-breaker, ties in that column produce a database-dependent ordering, so an option can be
 * silently dropped from or duplicated across pages as a client walks pagination.
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class CatalogsProductOptionInventoryQueryableFetcherPaginationTest {
    @MiskTestModule
    private val module = CatalogsProductOptionInventoryQueryableFetcherPaginationTestModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var fetcher: ProductOptionInventoryQueryableFetcher

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `pagination by NAME with tie-breaker returns each option exactly once across pages`() {
        val tokens = (1..5).map { createOptionWithProductName("Identical Name") }

        val collected = collectAllPages(SortBy.NAME, pageSize = 2)

        assertThat(collected).containsExactlyInAnyOrderElementsOf(tokens.map { it.id })
        assertThat(collected).doesNotHaveDuplicates()
    }

    @Test
    fun `pagination by NAME with tie-breaker yields the same ordering across calls`() {
        repeat(5) { createOptionWithProductName("Identical Name") }

        val firstCall = collectAllPages(SortBy.NAME, pageSize = 2)
        val secondCall = collectAllPages(SortBy.NAME, pageSize = 2)

        assertThat(firstCall).isEqualTo(secondCall)
    }

    @Test
    fun `pagination by SKU with tie-breaker returns each option exactly once across pages`() {
        val tokens = (1..5).map { createOptionWithSku("DUPLICATE-SKU") }

        val collected = collectAllPages(SortBy.SKU, pageSize = 2)

        assertThat(collected).containsExactlyInAnyOrderElementsOf(tokens.map { it.id })
        assertThat(collected).doesNotHaveDuplicates()
    }

    @Test
    fun `paginated results match a single-page fetch when primary sort column ties`() {
        repeat(4) { createOptionWithProductName("Identical Name") }

        // The contract clients care about: walking through pages must produce the same row order, and
        // therefore the same row set with no duplicates or skips, as fetching everything in a single page.
        val singlePage = fetchPage(SortBy.NAME, pageNumber = 1, pageSize = 4)
        val paginated = collectAllPages(SortBy.NAME, pageSize = 2)

        assertThat(paginated).isEqualTo(singlePage.inventoryOptions.map { it.token!! })
    }

    private fun collectAllPages(sortBy: SortBy, pageSize: Long): List<String> {
        val collected = mutableListOf<String>()
        var pageNumber = 1L
        while (true) {
            val page = fetchPage(sortBy, pageNumber, pageSize)
            collected += page.inventoryOptions.map { it.token!! }
            val pageCount = (page.totalResults + pageSize - 1) / pageSize
            if (pageNumber >= pageCount) break
            pageNumber++
        }
        return collected
    }

    private fun fetchPage(
        sortBy: SortBy,
        pageNumber: Long,
        pageSize: Long,
    ): ProductOptionInventoryQueryableFetcher.GetProductOptionsResult =
        actionScopedRequestInformationProvider.enteringActionScope {
            fetcher.getProductOptions(
                brandToken = brand.token,
                pageNumber = pageNumber,
                pageSize = pageSize,
                sortOrder = SortOrder.ASC,
                sortBy = sortBy,
                filterBy = FilterBy.FILTER_BY_UNKNOWN,
                state = null,
                query = null,
                optionLifecycleStates = null,
                effectiveLifecycleState = null,
                dormantProductsFilter = BooleanFilter.ALL,
            )
        }

    private fun createOptionWithProductName(productName: String): Token<PRODUCT_OPTION> {
        return productBuilderProvider.get()
            .setName(productName)
            .build(brand)
            .options[0].token!!.toToken()
    }

    private fun createOptionWithSku(sku: String): Token<PRODUCT_OPTION> {
        return productBuilderProvider.get()
            .setBrandCode(sku)
            .build(brand)
            .options[0].token!!.toToken()
    }
}
