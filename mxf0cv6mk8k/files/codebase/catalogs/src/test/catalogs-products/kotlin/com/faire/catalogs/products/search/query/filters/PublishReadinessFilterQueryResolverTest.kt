package com.faire.catalogs.products.search.query.filters

import com.faire.catalogs.products.search.query.filters.service.PublishReadinessFilterQueryResolver
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.product.BrandProductFilter
import com.faire.proto.product.BrandProductFilter.Comparator.EQUAL_TO
import com.faire.proto.product.BrandProductFilter.ProductViewColumn.IS_READY_TO_PUBLISH
import com.faire.vendor.elastic.elasticsearch.client.TestElasticsearchQueryBuilderFactory
import com.faire.vendor.elastic.elasticsearch.queries.Condition
import com.faire.vendor.elastic.elasticsearch.queries.ElasticsearchQueryBuilder
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class PublishReadinessFilterQueryResolverTest {
    private val queryBuilderFactory: ElasticsearchQueryBuilder.Factory =
        TestElasticsearchQueryBuilderFactory.createQueryBuilderFactory()

    @Test
    fun `ready matches drafts marked ready to publish`() {
        val result = PublishReadinessFilterQueryResolver.resolve(listOf(publishReadinessFilter(true)), queryBuilderFactory)

        assertThat(result!!.queryUnits).containsExactly(
            Condition.Equal("lifecycleState", "DRAFT"),
            Condition.Equal("isReadyToPublish", true),
        )
    }

    @Test
    fun `not ready matches drafts that aren't marked ready, including ones not computed yet`() {
        val result = PublishReadinessFilterQueryResolver.resolve(listOf(publishReadinessFilter(false)), queryBuilderFactory)

        assertThat(result!!.queryUnits).containsExactly(
            Condition.Equal("lifecycleState", "DRAFT"),
            Condition.NotEqual("isReadyToPublish", true),
        )
    }

    @Test
    fun `both values or no values apply no restriction`() {
        val bothValues = listOf(publishReadinessFilter(true), publishReadinessFilter(false))

        assertThat(PublishReadinessFilterQueryResolver.resolve(bothValues, queryBuilderFactory)).isNull()
        assertThat(PublishReadinessFilterQueryResolver.resolve(listOf(), queryBuilderFactory)).isNull()
    }

    private fun publishReadinessFilter(isReadyToPublish: Boolean): BrandProductFilter = BrandProductFilter(
        productViewColumn = IS_READY_TO_PUBLISH,
        type = BrandProductFilter.Type.BOOLEAN,
        comparator = EQUAL_TO,
        booleanValue = isReadyToPublish,
    )
}
