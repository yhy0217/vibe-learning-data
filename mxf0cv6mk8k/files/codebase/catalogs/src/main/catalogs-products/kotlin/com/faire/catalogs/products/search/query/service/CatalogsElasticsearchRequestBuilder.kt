package com.faire.catalogs.products.search.query.service

import co.elastic.clients.elasticsearch._types.FieldValue
import com.faire.catalogs.products.search.index.service.ProductIndex
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.search.elasticsearch.index.AliasedElasticsearchIndex
import com.faire.vendor.elastic.elasticsearch.aggregations.ElasticsearchAggregation
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchAggregationsSearchRequest
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchHitsSearchRequest
import com.faire.vendor.elastic.elasticsearch.client.TextMatchElasticsearchAggregationsSearchRequest
import com.faire.vendor.elastic.elasticsearch.queries.ElasticsearchKnnQueryBuilder
import com.faire.vendor.elastic.elasticsearch.queries.ElasticsearchQuery
import com.faire.vendor.elastic.elasticsearch.queries.ElasticsearchQueryBuilder
import com.faire.vendor.elastic.elasticsearch.sorting.ElasticsearchSortOption
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.KClass

@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogsElasticsearchRequestBuilder @Inject constructor(
    private val index: ProductIndex,
) {
    fun <T : Any> getHitRequest(
        size: Int,
        queryBuilder: ElasticsearchQuery<*>,
        documentClass: KClass<T>,
        preference: String? = null,
        sortOptions: List<ElasticsearchSortOption> = listOf(),
        from: Int? = 0,
        postFilter: ElasticsearchQueryBuilder? = null,
        sourceFieldsToInclude: List<String>? = null,
        searchAfter: List<FieldValue> = listOf(),
    ): ElasticsearchHitsSearchRequest<T> =
        ElasticsearchHitsSearchRequest(
            index = index.getAlias(AliasedElasticsearchIndex.Alias.READ),
            queryBuilder = queryBuilder,
            size = size,
            sortOptions = sortOptions,
            documentClass = documentClass,
            from = from,
            preference = preference,
            postFilter = postFilter,
            sourceFieldsToInclude = sourceFieldsToInclude,
            searchAfter = searchAfter,
        )

    fun getAggregationsSearchRequest(
        queryBuilder: ElasticsearchQuery<*>,
        aggregations: List<ElasticsearchAggregation>,
        postFilter: ElasticsearchQueryBuilder? = null,
    ): ElasticsearchAggregationsSearchRequest =
        when (queryBuilder) {
            is ElasticsearchQueryBuilder -> TextMatchElasticsearchAggregationsSearchRequest(
                index = index.getAlias(AliasedElasticsearchIndex.Alias.READ),
                queryBuilder = queryBuilder,
                postFilter = postFilter,
                aggregations = aggregations,
            )
            is ElasticsearchKnnQueryBuilder ->
                error("KNN not supported yet")
        }
}
