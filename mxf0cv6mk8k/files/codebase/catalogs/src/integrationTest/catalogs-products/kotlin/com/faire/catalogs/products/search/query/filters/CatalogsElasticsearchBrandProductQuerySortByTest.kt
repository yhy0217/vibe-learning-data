package com.faire.catalogs.products.search.query.filters

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.search.query.filters.service.CatalogsElasticsearchBrandProductQueryBuilder
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.product.GetBrandProductsRequest.SortBy
import com.faire.vendor.elastic.elasticsearch.ElasticsearchQuerySortByAssert.assertFieldSortOption
import com.faire.vendor.elastic.elasticsearch.sorting.ElasticsearchSortOrder
import com.faire.vendor.elastic.elasticsearch.sorting.FieldElasticsearchSortOption
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogsElasticsearchBrandProductQuerySortByTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandProductQueryBuilder: CatalogsElasticsearchBrandProductQueryBuilder

    @Test
    fun `buildSortOptions returns correct sort options for A_TO_Z`() {
        val sortOptions = brandProductQueryBuilder.buildSortOptions(SortBy.A_TO_Z)
        assertThat(sortOptions).hasSize(2)
        assertFieldSortOption(
            option = sortOptions.first(),
            expectedField = IndexedProduct.NAME_KEYWORD,
            expectedOrder = ElasticsearchSortOrder.ASC,
        )

        assertFieldSortOption(
            option = sortOptions.last(),
            expectedField = IndexedProduct.PRODUCT_CREATED_AT,
            expectedOrder = ElasticsearchSortOrder.ASC,
        )
    }

    @Test
    fun `buildKeysetSortOptions uses export name order with product token tiebreaker`() {
        val sortOptions = brandProductQueryBuilder.buildKeysetSortOptions(SortBy.A_TO_Z)
        assertThat(sortOptions).hasSize(3)
        assertFieldSortOption(
            option = sortOptions[0],
            expectedField = IndexedProduct.NAME_KEYWORD,
            expectedOrder = ElasticsearchSortOrder.ASC,
        )

        assertFieldSortOption(
            option = sortOptions[1],
            expectedField = IndexedProduct.PRODUCT_CREATED_AT,
            expectedOrder = ElasticsearchSortOrder.DESC,
        )

        assertFieldSortOption(
            option = sortOptions[2],
            expectedField = IndexedProduct.PRODUCT_TOKEN,
            expectedOrder = ElasticsearchSortOrder.ASC,
        )
    }

    @Test
    fun `buildKeysetSortOptions puts unpositioned products last in product arrangement order`() {
        val sortOptions = brandProductQueryBuilder.buildKeysetSortOptions(SortBy.PRODUCT_ARRANGEMENT)
        assertThat(sortOptions).hasSize(3)
        assertFieldSortOption(
            option = sortOptions[0],
            expectedField = IndexedProduct.MAKER_RELATIVE_POSITION,
            expectedOrder = ElasticsearchSortOrder.ASC,
            expectedMissing = FieldElasticsearchSortOption.MISSING_LAST,
        )

        assertFieldSortOption(
            option = sortOptions[1],
            expectedField = IndexedProduct.NAME_KEYWORD,
            expectedOrder = ElasticsearchSortOrder.ASC,
        )

        assertFieldSortOption(
            option = sortOptions[2],
            expectedField = IndexedProduct.PRODUCT_TOKEN,
            expectedOrder = ElasticsearchSortOrder.ASC,
        )
    }

    @Test
    fun `buildKeysetSortOptions rejects sort orders other than A_TO_Z and PRODUCT_ARRANGEMENT`() {
        assertThatThrownBy { brandProductQueryBuilder.buildKeysetSortOptions(SortBy.Z_TO_A) }
            .isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `buildSortOptions returns correct sort options for Z_TO_A`() {
        val sortOptions = brandProductQueryBuilder.buildSortOptions(SortBy.Z_TO_A)
        assertThat(sortOptions).hasSize(2)
        assertFieldSortOption(
            option = sortOptions.first(),
            expectedField = IndexedProduct.NAME_KEYWORD,
            expectedOrder = ElasticsearchSortOrder.DESC,
        )

        assertFieldSortOption(
            option = sortOptions.last(),
            expectedField = IndexedProduct.PRODUCT_CREATED_AT,
            expectedOrder = ElasticsearchSortOrder.ASC,
        )
    }

    @Test
    fun `buildSortOptions returns correct sort options for LAST_MODIFIED`() {
        val sortOptions = brandProductQueryBuilder.buildSortOptions(SortBy.LAST_MODIFIED)
        assertThat(sortOptions).hasSize(2)
        assertFieldSortOption(
            option = sortOptions.first(),
            expectedField = IndexedProduct.PRODUCT_UPDATED_AT,
            expectedOrder = ElasticsearchSortOrder.DESC,
        )

        assertFieldSortOption(
            option = sortOptions.last(),
            expectedField = IndexedProduct.PRODUCT_CREATED_AT,
            expectedOrder = ElasticsearchSortOrder.ASC,
        )
    }

    @Test
    fun `buildSortOptions returns correct sort options for PUBLISHED_FIRST`() {
        val sortOptions = brandProductQueryBuilder.buildSortOptions(SortBy.PUBLISHED_FIRST)
        assertThat(sortOptions).hasSize(2)

        assertFieldSortOption(
            option = sortOptions[0],
            expectedField = IndexedProduct.LIFECYCLE_STATE,
            expectedOrder = ElasticsearchSortOrder.DESC,
        )

        assertFieldSortOption(
            option = sortOptions[1],
            expectedField = IndexedProduct.PRODUCT_CREATED_AT,
            expectedOrder = ElasticsearchSortOrder.ASC,
        )
    }

    @Test
    fun `buildSortOptions returns correct sort options for CREATED_FIRST`() {
        val sortOptions = brandProductQueryBuilder.buildSortOptions(SortBy.CREATED_FIRST)
        assertThat(sortOptions).hasSize(1)
        assertFieldSortOption(
            option = sortOptions.first(),
            expectedField = IndexedProduct.PRODUCT_CREATED_AT,
            expectedOrder = ElasticsearchSortOrder.DESC,
        )
    }

    @Test
    fun `buildSortOptions returns correct sort options for legacy options`() {
        // Test BEST_SCORE_FIRST
        val firstSortOptions = brandProductQueryBuilder.buildSortOptions(SortBy.BEST_SCORE_FIRST)
        assertThat(firstSortOptions).hasSize(2)
        assertFieldSortOption(
            option = firstSortOptions.first(),
            expectedField = IndexedProduct.NAME_KEYWORD,
            expectedOrder = ElasticsearchSortOrder.ASC,
        )

        assertFieldSortOption(
            option = firstSortOptions.last(),
            expectedField = IndexedProduct.PRODUCT_CREATED_AT,
            expectedOrder = ElasticsearchSortOrder.ASC,
        )

        // Test BEST_SCORE_LAST
        val lastSortOptions = brandProductQueryBuilder.buildSortOptions(SortBy.BEST_SCORE_LAST)
        assertThat(lastSortOptions).hasSize(2)
        assertFieldSortOption(
            option = lastSortOptions.first(),
            expectedField = IndexedProduct.NAME_KEYWORD,
            expectedOrder = ElasticsearchSortOrder.ASC,
        )

        assertFieldSortOption(
            option = lastSortOptions.last(),
            expectedField = IndexedProduct.PRODUCT_CREATED_AT,
            expectedOrder = ElasticsearchSortOrder.ASC,
        )
    }
}
