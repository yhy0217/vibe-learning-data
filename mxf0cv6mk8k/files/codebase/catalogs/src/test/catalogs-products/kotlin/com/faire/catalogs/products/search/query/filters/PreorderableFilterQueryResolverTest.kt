package com.faire.catalogs.products.search.query.filters

import com.faire.catalogs.products.search.query.filters.service.PreorderableFilterQueryResolver
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.product.BrandProductFilter
import com.faire.proto.product.BrandProductFilter.Comparator.EQUAL_TO
import com.faire.proto.product.BrandProductFilter.ProductViewColumn.PREORDERABLE
import com.faire.vendor.elastic.elasticsearch.ElasticsearchQueryBuilderAssert.Companion.assertQueryBuilder
import com.faire.vendor.elastic.elasticsearch.client.TestElasticsearchQueryBuilderFactory
import com.faire.vendor.elastic.elasticsearch.queries.Condition
import com.faire.vendor.elastic.elasticsearch.queries.ElasticsearchQueryBuilder
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class PreorderableFilterQueryResolverTest {
    private val queryBuilderFactory: ElasticsearchQueryBuilder.Factory =
        TestElasticsearchQueryBuilderFactory.createQueryBuilderFactory()

    @Test
    fun `true matches the option-level field or the product flag so documents without the new field still match`() {
        val result = PreorderableFilterQueryResolver.resolve(listOf(preorderableFilter(true)), queryBuilderFactory)!!

        assertThat(result.queryUnits).hasSize(1)
        assertQueryBuilder(result)
            .hasShould(Condition.Equal("hasPreorderOption", true))
            .hasShould(Condition.Equal("preorderable", true))
    }

    @Test
    fun `false excludes only true values so documents without the new field count as non-preorder`() {
        val result = PreorderableFilterQueryResolver.resolve(listOf(preorderableFilter(false)), queryBuilderFactory)!!

        assertThat(result.queryUnits).containsExactly(
            Condition.NotEqual("hasPreorderOption", true),
            Condition.NotEqual("preorderable", true),
        )
    }

    @Test
    fun `true and false together apply no restriction`() {
        val result = PreorderableFilterQueryResolver.resolve(
            listOf(preorderableFilter(true), preorderableFilter(false)),
            queryBuilderFactory,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `no preorderable filters apply no restriction`() {
        assertThat(PreorderableFilterQueryResolver.resolve(listOf(), queryBuilderFactory)).isNull()
    }

    private fun preorderableFilter(preorderable: Boolean) = BrandProductFilter(
        productViewColumn = PREORDERABLE,
        type = BrandProductFilter.Type.BOOLEAN,
        comparator = EQUAL_TO,
        booleanValue = preorderable,
    )
}
