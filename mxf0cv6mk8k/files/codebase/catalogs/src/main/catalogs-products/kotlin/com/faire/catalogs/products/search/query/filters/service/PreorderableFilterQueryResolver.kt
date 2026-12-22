package com.faire.catalogs.products.search.query.filters.service

import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.proto.product.BrandProductFilter
import com.faire.vendor.elastic.elasticsearch.queries.ElasticsearchQueryBuilder

internal object PreorderableFilterQueryResolver {
    fun resolve(
        filters: List<BrandProductFilter>,
        queryBuilderFactory: ElasticsearchQueryBuilder.Factory,
    ): ElasticsearchQueryBuilder? {
        val requestedValues = filters.mapNotNullTo(mutableSetOf()) { it.booleanValue }
        return when (requestedValues.singleOrNull()) {
            true -> queryBuilderFactory.create().should(
                listOf(
                    queryBuilderFactory.create().addEq(IndexedProduct.HAS_PREORDER_OPTION, true),
                    queryBuilderFactory.create().addEq(IndexedProduct.PREORDERABLE, true),
                ),
            )
            false -> queryBuilderFactory.create()
                .mustNot(queryBuilderFactory.create().addEq(IndexedProduct.HAS_PREORDER_OPTION, true))
                .mustNot(queryBuilderFactory.create().addEq(IndexedProduct.PREORDERABLE, true))
            null -> null
        }
    }
}
