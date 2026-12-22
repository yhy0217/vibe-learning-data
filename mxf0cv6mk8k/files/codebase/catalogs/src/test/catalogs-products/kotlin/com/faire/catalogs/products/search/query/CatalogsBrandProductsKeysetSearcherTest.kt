package com.faire.catalogs.products.search.query

import co.elastic.clients.elasticsearch._types.FieldValue
import com.faire.api.isIllegalArgumentException
import com.faire.catalogs.products.search.query.service.CatalogsBrandProductsKeysetSearcher
import com.faire.catalogs.products.search.query.service.CatalogsIndexedProductsSearchHelper
import com.faire.catalogs.products.search.query.service.KeysetProductsPage
import com.faire.catalogs.products.service.BrandProductsSearchService.GetProductsAfterRequest
import com.faire.catalogs.products.service.BrandProductsSearchService.InternalProductFilters
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.proto.product.GetBrandProductsRequest.SortBy.A_TO_Z
import com.faire.vendor.elastic.elasticsearch.queries.ElasticsearchQueryBuilder
import com.faire.vendor.elastic.elasticsearch.sorting.ElasticsearchSortOption
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val PAGE_SIZE = 2

private val SEARCH_AFTER = listOf(FieldValue.of("alpha"), FieldValue.of(1L), FieldValue.of("p_1"))
private val NEXT_SEARCH_AFTER = listOf(FieldValue.of("beta"), FieldValue.of(2L), FieldValue.of("p_2"))

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogsBrandProductsKeysetSearcherTest {
    private val brandToken = Token.generate<BRAND>()
    private val sortOptions = List(3) { mockk<ElasticsearchSortOption>() }
    private val queryBuilder = mockk<ElasticsearchQueryBuilder>()
    private val indexedProductsHelper = mockk<CatalogsIndexedProductsSearchHelper>()
    private val searcher = CatalogsBrandProductsKeysetSearcher(
        brandProductQueryBuilder = mockk {
            every { buildKeysetSortOptions(A_TO_Z) } returns sortOptions
            every { build(brandToken, any()) } returns queryBuilder
        },
        indexedProductsHelper = indexedProductsHelper,
    )

    @Test
    fun `searches the brand's keyset sort after the given sort values and returns the next ones`() {
        val expectedProducts = listOf(Product(token = Token.generate<PRODUCT>().id))
        every {
            indexedProductsHelper.fetchProductsAfter(
                brandToken = brandToken,
                queryBuilder = queryBuilder,
                sortOptions = sortOptions,
                pageSize = PAGE_SIZE,
                searchAfter = SEARCH_AFTER,
                overrideLocaleKey = null,
            )
        } returns KeysetProductsPage(products = expectedProducts, nextSearchAfter = NEXT_SEARCH_AFTER)

        val result = searcher.queryProductsAfter(request(SEARCH_AFTER))

        with(result) {
            assertThat(products).isSameAs(expectedProducts)
            assertThat(nextSearchAfter).isSameAs(NEXT_SEARCH_AFTER)
        }
    }

    @Test
    fun `rejects sort values whose length does not match the keyset sort`() {
        assertThatThrownBy {
            searcher.queryProductsAfter(request(listOf(FieldValue.of("alpha"))))
        }.isIllegalArgumentException("searchAfter has 1 sort values, expected 3")
    }

    private fun request(searchAfter: List<FieldValue>): GetProductsAfterRequest = GetProductsAfterRequest(
        brandToken = brandToken,
        pageSize = PAGE_SIZE,
        sortBy = A_TO_Z,
        productFilters = InternalProductFilters(),
        overrideLocaleKey = null,
        searchAfter = searchAfter,
    )
}
