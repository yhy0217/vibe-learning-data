package com.faire.catalogs.products.search.query.filters.service

import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.common.mapNotNullToSet
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.product.BrandProductFilter
import com.faire.vendor.elastic.elasticsearch.queries.ElasticsearchQueryBuilder

internal object PublishReadinessFilterQueryResolver {
    fun resolve(
        filters: List<BrandProductFilter>,
        queryBuilderFactory: ElasticsearchQueryBuilder.Factory,
    ): ElasticsearchQueryBuilder? {
        val requestedValues = filters.mapNotNullToSet { it.booleanValue }
        return when (requestedValues.singleOrNull()) {
            true -> queryBuilderFactory.create()
                .addEq(IndexedProduct.LIFECYCLE_STATE, DRAFT.name)
                .addEq(IndexedProduct.IS_READY_TO_PUBLISH, true)
            false -> queryBuilderFactory.create()
                .addEq(IndexedProduct.LIFECYCLE_STATE, DRAFT.name)
                .mustNot(queryBuilderFactory.create().addEq(IndexedProduct.IS_READY_TO_PUBLISH, true))
            null -> null
        }
    }
}
