package com.faire.catalogs.products.search.query

import com.faire.catalogs.products.search.query.filters.service.CatalogsElasticsearchBrandProductQueryBuilder
import com.faire.catalogs.products.search.query.filters.service.CatalogsElasticsearchSearchEligibleQueryBuilder
import com.faire.catalogs.products.search.query.service.CatalogsBrandProductsSearchServiceIndexedDataLoader
import com.faire.catalogs.products.search.query.service.CatalogsIndexedProductsSearchHelper
import com.faire.catalogs.products.search.query.service.IndexedProductSignalsHit
import com.faire.catalogs.products.search.query.service.ProductsWithSignals
import com.faire.catalogs.products.service.BrandProductsSearchService.GetProductsRequest
import com.faire.catalogs.products.service.BrandProductsSearchService.InternalProductFilters
import com.faire.catalogs.products.service.BrandProductsSearchService.ProductSearchFilter
import com.faire.catalogs.products.service.BrandProductsSearchService.ProductSelectabilityFilter
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.data.SearchEligibleProductsRequest
import com.faire.proto.data.SearchEligibleProductsRequest.PreorderFilter
import com.faire.proto.product.BrandProductsFilterRequest.StateCategory
import com.faire.proto.product.GetBrandProductsRequest.SortBy
import com.faire.types.Trie
import com.faire.vendor.elastic.elasticsearch.aggregations.ElasticsearchAggregation
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchAggregationsSearchResponse.Aggregations
import com.faire.vendor.elastic.elasticsearch.queries.ElasticsearchQueryBuilder
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test

private const val TOTAL_COUNT = "total_count"
private const val BESTSELLER_COUNT = "bestseller_count"

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogsBrandProductsSearchServiceIndexedDataLoaderPaginationTest {
    private val brandToken = Token.generate<BRAND>()

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    // region queryProducts

    @Test
    fun `queryProducts returns no products but preserves counts when the offset is out of bounds`() {
        val signalFetches = mutableListOf<FetchRequest>()
        val helper = helperReturning(
            aggregations = aggregationsOf(TOTAL_COUNT to 42L, BESTSELLER_COUNT to 7L),
            outOfBounds = true,
            signalFetches = signalFetches,
        )
        val loader = newLoader(helper)

        val result = loader.queryProducts(request(pageNumber = 1001, pageSize = 10))

        assertThat(result.products).isEmpty()
        assertThat(result.totalCount).isEqualTo(42L)
        assertThat(result.bestsellerCount).isEqualTo(7L)
        assertThat(signalFetches).isEmpty()
    }

    @Test
    fun `queryProducts defaults both counts to zero when the aggregations are absent`() {
        val loader = newLoader(helperReturning(aggregations = Aggregations.EMPTY))

        val result = loader.queryProducts(request())

        assertThat(result.totalCount).isEqualTo(0L)
        assertThat(result.bestsellerCount).isEqualTo(0L)
    }

    @Test
    fun `queryProducts asks for offset zero on the first page`() {
        val signalFetches = mutableListOf<FetchRequest>()
        val loader = newLoader(helperReturning(signalFetches = signalFetches))

        loader.queryProducts(request(pageNumber = 1, pageSize = 25))

        assertThat(signalFetches.single().offset).isEqualTo(0)
    }

    @Test
    fun `queryProducts derives the offset from the page number and page size`() {
        val signalFetches = mutableListOf<FetchRequest>()
        val loader = newLoader(helperReturning(signalFetches = signalFetches))

        loader.queryProducts(request(pageNumber = 4, pageSize = 25))

        assertThat(signalFetches.single().offset).isEqualTo(75)
        assertThat(signalFetches.single().pageSize).isEqualTo(25)
    }

    @Test
    fun `queryProducts returns the products and signals produced by the helper`() {
        val productToken = Token.generate<PRODUCT>()
        val signals = IndexedProductSignalsHit(isSellingFast = true)
        val loader = newLoader(
            helperReturning(
                aggregations = aggregationsOf(TOTAL_COUNT to 1L),
                productsWithSignals = ProductsWithSignals(
                    products = listOf(Product(token = productToken.id)),
                    signalsByProductToken = mapOf(productToken to signals),
                ),
            ),
        )

        val result = loader.queryProducts(request())

        assertThat(result.products.map { it.token }).containsExactly(productToken.id)
        assertThat(result.signalsByProductToken).containsEntry(productToken, signals)
    }

    @Test
    fun `queryProducts builds the page and bestseller queries from the request filters and sort`() {
        val filters = InternalProductFilters(query = "Jewelry", state = StateCategory.PUBLISHED)
        val builtFilters = mutableListOf<InternalProductFilters>()
        val sorts = mutableListOf<SortBy>()
        val queryBuilder = mockk<CatalogsElasticsearchBrandProductQueryBuilder>(relaxed = true)
        every { queryBuilder.build(brandToken, any()) } answers {
            builtFilters += secondArg<InternalProductFilters>()
            mockk(relaxed = true)
        }
        every { queryBuilder.buildSortOptions(any()) } answers {
            sorts += firstArg<SortBy>()
            listOf()
        }
        val loader = newLoader(
            helper = helperReturning(),
            brandProductQueryBuilder = queryBuilder,
        )

        loader.queryProducts(request(productFilters = filters, sortBy = SortBy.Z_TO_A))

        assertThat(builtFilters).containsExactly(filters, filters.copy(isBrandBestseller = true))
        assertThat(sorts).containsExactly(SortBy.Z_TO_A)
    }

    // endregion

    // region getCountsByRequestedState

    @Test
    fun `getCountsByRequestedState returns a count for every state category`() {
        val counts = CatalogsElasticsearchBrandProductQueryBuilder.STATE_CATEGORIES
            .mapIndexed { index, category -> category.name to index.toLong() }
        val loader = newLoader(helperReturning(aggregations = aggregationsOf(*counts.toTypedArray())))

        val result = loader.getCountsByRequestedState(request())

        assertThat(result.keys)
            .containsExactlyInAnyOrderElementsOf(CatalogsElasticsearchBrandProductQueryBuilder.STATE_CATEGORIES)
        for ((index, count) in counts.withIndex()) {
            val (name, _) = count
            assertThat(result.getValue(StateCategory.valueOf(name))).isEqualTo(index.toLong())
        }
    }

    @Test
    fun `getCountsByRequestedState defaults a missing state category to zero`() {
        val loader = newLoader(helperReturning(aggregations = Aggregations.EMPTY))

        val result = loader.getCountsByRequestedState(request())

        assertThat(result.values).containsOnly(0L)
        assertThat(result).hasSize(CatalogsElasticsearchBrandProductQueryBuilder.STATE_CATEGORIES.size)
    }

    @Test
    fun `getCountsByRequestedState clears only the state filter so every state is counted`() {
        val builtFilters = mutableListOf<InternalProductFilters>()
        val queryBuilder = mockk<CatalogsElasticsearchBrandProductQueryBuilder>(relaxed = true)
        every { queryBuilder.build(any(), any()) } answers {
            builtFilters += secondArg<InternalProductFilters>()
            mockk(relaxed = true)
        }
        val loader = newLoader(
            helper = helperReturning(aggregations = Aggregations.EMPTY),
            brandProductQueryBuilder = queryBuilder,
        )

        loader.getCountsByRequestedState(
            request(productFilters = InternalProductFilters(state = StateCategory.DRAFT, query = "Jewelry")),
        )

        assertThat(builtFilters).isNotEmpty()
        assertThat(builtFilters).containsOnly(InternalProductFilters(query = "Jewelry"))
    }

    // endregion

    // region getProductTaxonomyTypes

    @Test
    fun `getProductTaxonomyTypes returns an empty list without touching the database when no facets match`() {
        var wireAdapterRequested = false
        val loader = newLoader(
            helper = helperReturning(aggregations = Aggregations.EMPTY),
            transactor = mockk(),
        )

        val result = loader.getProductTaxonomyTypes(request()) {
            wireAdapterRequested = true
            mockk(relaxed = true)
        }

        assertThat(result).isEmpty()
        assertThat(wireAdapterRequested).isFalse()
    }

    // endregion

    // region getPaginatedProducts

    @Test
    fun `getPaginatedProducts returns no results but preserves the total count when the offset is out of bounds`() {
        val fetches = mutableListOf<FetchRequest>()
        val helper = helperReturning(
            aggregations = aggregationsOf(TOTAL_COUNT to 30L),
            outOfBounds = true,
            fetches = fetches,
        )
        val loader = newLoader(helper)

        val result = loader.getPaginatedProducts(pageNumber = 1001, pageSize = 10)

        assertThat(result.results).isEmpty()
        assertThat(result.totalCount).isEqualTo(30L)
        assertThat(fetches).isEmpty()
    }

    @Test
    fun `getPaginatedProducts shrinks the total count when a partial page comes back`() {
        val loader = newLoader(
            helperReturning(
                aggregations = aggregationsOf(TOTAL_COUNT to 50L),
                products = products(2),
            ),
        )

        val result = loader.getPaginatedProducts(pageNumber = 2, pageSize = 5)

        assertThat(result.results).hasSize(2)
        assertThat(result.totalCount).isEqualTo(7L)
    }

    @Test
    fun `getPaginatedProducts keeps the elasticsearch total count when a full page comes back`() {
        val loader = newLoader(
            helperReturning(
                aggregations = aggregationsOf(TOTAL_COUNT to 50L),
                products = products(5),
            ),
        )

        val result = loader.getPaginatedProducts(pageNumber = 2, pageSize = 5)

        assertThat(result.results).hasSize(5)
        assertThat(result.totalCount).isEqualTo(50L)
    }

    @Test
    fun `getPaginatedProducts issues a single query when there are no selectability conditions`() {
        val fetches = mutableListOf<FetchRequest>()
        val helper = helperReturning(
            aggregations = aggregationsOf(TOTAL_COUNT to 2L),
            products = products(2),
            fetches = fetches,
        )
        val loader = newLoader(
            helper,
            searchEligibleQueryBuilder = eligibleQueryBuilder(selectabilitySubQuery = null),
        )

        val result = loader.getPaginatedProducts(returnUnselectableProducts = true)

        assertThat(result.results).hasSize(2)
        assertThat(result.totalCount).isEqualTo(2L)
        assertThat(fetches).hasSize(1)
    }

    @Test
    fun `getPaginatedProducts asks only for selectable products when the page fits inside them`() {
        val requests = mutableListOf<FetchRequest>()
        val helper = helperRecordingFetches(
            requests = requests,
            aggregationsByQuery = listOf(10L, 6L),
            productsPerFetch = listOf(products(3), listOf()),
        )
        val loader = newLoader(helper, searchEligibleQueryBuilder = eligibleQueryBuilder())

        val result = loader.getPaginatedProducts(
            pageNumber = 1,
            pageSize = 3,
            returnUnselectableProducts = true,
        )

        assertThat(requests).hasSize(2)
        assertThat(requests[0].offset).isEqualTo(0)
        assertThat(requests[0].pageSize).isEqualTo(3)
        assertThat(requests[1].pageSize).isEqualTo(0)
        assertThat(result.results).hasSize(3)
    }

    @Test
    fun `getPaginatedProducts splits the page across the selectable and unselectable boundary`() {
        val requests = mutableListOf<FetchRequest>()
        val helper = helperRecordingFetches(
            requests = requests,
            aggregationsByQuery = listOf(10L, 6L),
            productsPerFetch = listOf(products(2), products(2)),
        )
        val loader = newLoader(helper, searchEligibleQueryBuilder = eligibleQueryBuilder())

        val result = loader.getPaginatedProducts(
            pageNumber = 2,
            pageSize = 4,
            returnUnselectableProducts = true,
        )

        assertThat(requests).hasSize(2)
        assertThat(requests[0].offset).isEqualTo(4)
        assertThat(requests[0].pageSize).isEqualTo(2)
        assertThat(requests[1].offset).isEqualTo(0)
        assertThat(requests[1].pageSize).isEqualTo(2)
        assertThat(result.totalCount).isEqualTo(10L)
    }

    @Test
    fun `getPaginatedProducts asks only for unselectable products when the page starts past the selectable count`() {
        val requests = mutableListOf<FetchRequest>()
        val helper = helperRecordingFetches(
            requests = requests,
            aggregationsByQuery = listOf(10L, 4L),
            productsPerFetch = listOf(listOf(), products(3)),
        )
        val loader = newLoader(helper, searchEligibleQueryBuilder = eligibleQueryBuilder())

        loader.getPaginatedProducts(
            pageNumber = 3,
            pageSize = 3,
            returnUnselectableProducts = true,
        )

        assertThat(requests).hasSize(2)
        assertThat(requests[0].pageSize).isEqualTo(0)
        assertThat(requests[1].offset).isEqualTo(2)
        assertThat(requests[1].pageSize).isEqualTo(3)
    }

    @Test
    fun `getPaginatedProducts passes the search inputs to the query builder`() {
        val selectabilityFilter = ProductSelectabilityFilter(
            excludeNotForSaleProducts = true,
            preorderFilter = PreorderFilter.ONLY,
            shippingWindow = null,
        )
        val searchFilter = ProductSearchFilter.DEFAULT.copy(excludeCustomizableProducts = true)
        val builtQueries = mutableListOf<EligibleQuery>()
        val sorts = mutableListOf<SearchEligibleProductsRequest.SortBy?>()
        val queryBuilder = eligibleQueryBuilder()
        every { queryBuilder.build(any(), any(), any(), any(), any(), any()) } answers {
            builtQueries += EligibleQuery(
                brandToken = firstArg(),
                query = secondArg(),
                prefixMatchSkuOnly = thirdArg(),
                selectabilityFilter = arg(3),
                returnUnselectableProducts = arg(4),
                searchFilter = arg(5),
            )
            mockk(relaxed = true)
        }
        every { queryBuilder.buildSortOptions(any()) } answers {
            sorts += firstArg<SearchEligibleProductsRequest.SortBy?>()
            listOf()
        }
        val loader = newLoader(helperReturning(), searchEligibleQueryBuilder = queryBuilder)

        loader.getPaginatedProducts(
            brandToken = brandToken,
            pageNumber = 1,
            pageSize = 10,
            query = "Alpha",
            prefixMatchSkuOnly = true,
            enableOptionLevelFiltering = false,
            selectabilityFilter = selectabilityFilter,
            returnUnselectableProducts = false,
            searchFilter = searchFilter,
            sortBy = SearchEligibleProductsRequest.SortBy.RECENTLY_CREATED,
        )

        assertThat(builtQueries).containsExactly(
            EligibleQuery(
                brandToken = brandToken,
                query = "Alpha",
                prefixMatchSkuOnly = true,
                selectabilityFilter = selectabilityFilter,
                returnUnselectableProducts = false,
                searchFilter = searchFilter,
            ),
        )
        assertThat(sorts).containsExactly(SearchEligibleProductsRequest.SortBy.RECENTLY_CREATED)
    }

    @Test
    fun `getPaginatedProducts returns selectable products ahead of unselectable ones`() {
        val selectable = products(2)
        val unselectable = products(2)
        val helper = helperRecordingFetches(
            requests = mutableListOf(),
            aggregationsByQuery = listOf(4L, 2L),
            productsPerFetch = listOf(selectable, unselectable),
        )
        val loader = newLoader(helper, searchEligibleQueryBuilder = eligibleQueryBuilder())

        val result = loader.getPaginatedProducts(pageSize = 4, returnUnselectableProducts = true)

        assertThat(result.results.map { it.token })
            .containsExactlyElementsOf((selectable + unselectable).map { it.token })
        assertThat(result.totalCount).isEqualTo(4L)
    }

    // endregion

    // region helpers

    private data class FetchRequest(val pageSize: Int, val offset: Int, val totalCount: Long)

    private data class EligibleQuery(
        val brandToken: Token<BRAND>,
        val query: String?,
        val prefixMatchSkuOnly: Boolean,
        val selectabilityFilter: ProductSelectabilityFilter,
        val returnUnselectableProducts: Boolean,
        val searchFilter: ProductSearchFilter,
    )

    private fun aggregationsOf(vararg counts: Pair<String, Long>): Aggregations {
        return Aggregations(Trie()).apply {
            for ((name, count) in counts) { overrideFacet(listOf(name), count) }
        }
    }

    private fun products(count: Int): List<Product> {
        return List(count) { Product(token = Token.generate<PRODUCT>().id) }
    }

    private fun helperReturning(
        aggregations: Aggregations = aggregationsOf(TOTAL_COUNT to 0L),
        outOfBounds: Boolean = false,
        products: List<Product> = listOf(),
        productsWithSignals: ProductsWithSignals = ProductsWithSignals(
            products = products,
            signalsByProductToken = mapOf(),
        ),
        signalFetches: MutableList<FetchRequest> = mutableListOf(),
        fetches: MutableList<FetchRequest> = mutableListOf(),
    ): CatalogsIndexedProductsSearchHelper {
        val helper = mockk<CatalogsIndexedProductsSearchHelper>()
        every { helper.getAggregatedCounts(any(), any()) } returns aggregations
        every { helper.isOffsetOutOfBounds(any(), any()) } returns outOfBounds
        every {
            helper.fetchProductsWithSignalsAndBackfill(any(), any(), any(), any(), any(), any())
        } answers {
            signalFetches += FetchRequest(pageSize = thirdArg(), offset = arg(3), totalCount = arg(4))
            productsWithSignals
        }
        every {
            helper.fetchProductsWithBackfill(any(), any(), any(), any(), any(), any())
        } answers {
            fetches += FetchRequest(pageSize = thirdArg(), offset = arg(3), totalCount = arg(4))
            products
        }
        return helper
    }

    private fun helperRecordingFetches(
        requests: MutableList<FetchRequest>,
        aggregationsByQuery: List<Long>,
        productsPerFetch: List<List<Product>> = listOf(listOf(), listOf()),
    ): CatalogsIndexedProductsSearchHelper {
        val helper = mockk<CatalogsIndexedProductsSearchHelper>()
        every { helper.isOffsetOutOfBounds(any(), any()) } returns false
        var aggregationCall = 0
        every { helper.getAggregatedCounts(any(), any()) } answers {
            aggregationsOf(TOTAL_COUNT to aggregationsByQuery[minOf(aggregationCall++, aggregationsByQuery.lastIndex)])
        }
        var fetchCall = 0
        every {
            helper.fetchProductsWithBackfill(any(), any(), any(), any(), any(), any())
        } answers {
            requests += FetchRequest(
                pageSize = thirdArg(),
                offset = arg(3),
                totalCount = arg(4),
            )
            productsPerFetch[minOf(fetchCall++, productsPerFetch.lastIndex)]
        }
        return helper
    }

    private fun eligibleQueryBuilder(
        selectabilitySubQuery: ElasticsearchQueryBuilder? = mockk(relaxed = true),
    ): CatalogsElasticsearchSearchEligibleQueryBuilder {
        val builder = mockk<CatalogsElasticsearchSearchEligibleQueryBuilder>(relaxed = true)
        every { builder.buildSelectabilityFilterQuery(any()) } returns selectabilitySubQuery
        every { builder.buildTotalCountAggregation(any()) } returns
            mockk<ElasticsearchAggregation>(relaxed = true) {
                every { name } returns TOTAL_COUNT
            }
        return builder
    }

    private fun newLoader(
        helper: CatalogsIndexedProductsSearchHelper,
        transactor: Transactor = mockk(relaxed = true),
        brandProductQueryBuilder: CatalogsElasticsearchBrandProductQueryBuilder = mockk(relaxed = true),
        searchEligibleQueryBuilder: CatalogsElasticsearchSearchEligibleQueryBuilder = eligibleQueryBuilder(),
    ): CatalogsBrandProductsSearchServiceIndexedDataLoader {
        return CatalogsBrandProductsSearchServiceIndexedDataLoader(
            transactor = transactor,
            brandProductQueryBuilder = brandProductQueryBuilder,
            searchEligibleQueryBuilder = searchEligibleQueryBuilder,
            indexedProductsHelper = helper,
        )
    }

    private fun request(
        pageNumber: Long = 1,
        pageSize: Long = 10,
        productFilters: InternalProductFilters = InternalProductFilters(),
        sortBy: SortBy = SortBy.A_TO_Z,
    ): GetProductsRequest = GetProductsRequest(
        brandToken = brandToken,
        pageNumber = pageNumber,
        pageSize = pageSize,
        sortBy = sortBy,
        productFilters = productFilters,
        overrideLocaleKey = null,
    )

    private fun CatalogsBrandProductsSearchServiceIndexedDataLoader.getPaginatedProducts(
        pageNumber: Int = 1,
        pageSize: Int = 10,
        returnUnselectableProducts: Boolean = false,
    ) = getPaginatedProducts(
        brandToken = brandToken,
        pageNumber = pageNumber,
        pageSize = pageSize,
        query = null,
        prefixMatchSkuOnly = false,
        enableOptionLevelFiltering = false,
        selectabilityFilter = ProductSelectabilityFilter(
            excludeNotForSaleProducts = false,
            preorderFilter = PreorderFilter.ALL,
            shippingWindow = null,
        ),
        returnUnselectableProducts = returnUnselectableProducts,
        searchFilter = ProductSearchFilter.DEFAULT,
        sortBy = null,
    )

    // endregion
}
