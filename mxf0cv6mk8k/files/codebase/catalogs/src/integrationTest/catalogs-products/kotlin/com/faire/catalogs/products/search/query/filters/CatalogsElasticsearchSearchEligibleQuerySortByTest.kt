package com.faire.catalogs.products.search.query.filters

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.search.query.filters.service.CatalogsElasticsearchSearchEligibleQueryBuilder
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.SearchEligibleProductsRequest.SortBy
import com.faire.vendor.elastic.elasticsearch.ElasticsearchQuerySortByAssert.assertFieldSortOption
import com.faire.vendor.elastic.elasticsearch.sorting.ElasticsearchSortOrder
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogsElasticsearchSearchEligibleQuerySortByTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var queryBuilder: CatalogsElasticsearchSearchEligibleQueryBuilder

    @Test
    fun `buildSortOptions returns correct sort options for RECENTLY_CREATED`() {
        val sortOptions = queryBuilder.buildSortOptions(SortBy.RECENTLY_CREATED)
        assertThat(sortOptions).hasSize(2)

        assertFieldSortOption(
            option = sortOptions[0],
            expectedField = IndexedProduct.PRODUCT_CREATED_AT,
            expectedOrder = ElasticsearchSortOrder.DESC,
        )
        assertFieldSortOption(
            option = sortOptions[1],
            expectedField = IndexedProduct.PRODUCT_TOKEN,
            expectedOrder = ElasticsearchSortOrder.ASC,
        )
    }

    @Test
    fun `buildSortOptions returns correct sort options for A_TO_Z`() {
        val sortOptions = queryBuilder.buildSortOptions(SortBy.A_TO_Z)
        assertThat(sortOptions).hasSize(2)

        assertFieldSortOption(
            option = sortOptions[0],
            expectedField = IndexedProduct.NAME_KEYWORD,
            expectedOrder = ElasticsearchSortOrder.ASC,
        )
        assertFieldSortOption(
            option = sortOptions[1],
            expectedField = IndexedProduct.PRODUCT_CREATED_AT,
            expectedOrder = ElasticsearchSortOrder.ASC,
        )
    }

    @Test
    fun `buildSortOptions with null defaults to updatedAt DESC`() {
        val sortOptions = queryBuilder.buildSortOptions(null)
        assertThat(sortOptions).hasSize(2)

        assertFieldSortOption(
            option = sortOptions[0],
            expectedField = IndexedProduct.PRODUCT_UPDATED_AT,
            expectedOrder = ElasticsearchSortOrder.DESC,
        )
        assertFieldSortOption(
            option = sortOptions[1],
            expectedField = IndexedProduct.PRODUCT_TOKEN,
            expectedOrder = ElasticsearchSortOrder.ASC,
        )
    }

    @Test
    fun `buildSortOptions with SORT_BY_UNKNOWN defaults to updatedAt DESC`() {
        val sortOptions = queryBuilder.buildSortOptions(SortBy.SORT_BY_UNKNOWN)
        assertThat(sortOptions).hasSize(2)

        assertFieldSortOption(
            option = sortOptions[0],
            expectedField = IndexedProduct.PRODUCT_UPDATED_AT,
            expectedOrder = ElasticsearchSortOrder.DESC,
        )
        assertFieldSortOption(
            option = sortOptions[1],
            expectedField = IndexedProduct.PRODUCT_TOKEN,
            expectedOrder = ElasticsearchSortOrder.ASC,
        )
    }
}
