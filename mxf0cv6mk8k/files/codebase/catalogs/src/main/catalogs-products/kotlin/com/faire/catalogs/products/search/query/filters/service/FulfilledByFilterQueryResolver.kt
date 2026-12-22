package com.faire.catalogs.products.search.query.filters.service

import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.product.fulfillment.FaireFulfillmentStrategies
import com.faire.proto.product.BrandProductFilter
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.vendor.elastic.elasticsearch.queries.ElasticsearchQueryBuilder

/**
 * Builds the queries for [BrandProductFilter.ProductViewColumn.FULFILLED_BY] filters, one per filter. A
 * "Fulfilled by Faire" filter matches every strategy in [FaireFulfillmentStrategies.ALL].
 */
internal object FulfilledByFilterQueryResolver {
    private val FAIRE_FULFILLMENT_STRATEGY_NAMES = FaireFulfillmentStrategies.ALL.map { it.name }

    fun resolve(
        filters: List<BrandProductFilter>,
        queryBuilderFactory: ElasticsearchQueryBuilder.Factory,
    ): List<ElasticsearchQueryBuilder> = filters.mapNotNull { filter -> resolve(filter, queryBuilderFactory) }

    private fun resolve(
        filter: BrandProductFilter,
        queryBuilderFactory: ElasticsearchQueryBuilder.Factory,
    ): ElasticsearchQueryBuilder? {
        val strategy = filter.stringValue ?: return null
        val comparator = filter.comparator ?: return null
        if (
            comparator == BrandProductFilter.Comparator.EQUAL_TO &&
            strategy == ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE.name
        ) {
            return queryBuilderFactory.create().addIn(
                fieldName = IndexedProduct.OPTION_FULFILLMENT_STRATEGY,
                fieldValues = FAIRE_FULFILLMENT_STRATEGY_NAMES,
            )
        }
        return comparator.apply(
            fieldValue = strategy,
            fieldName = IndexedProduct.OPTION_FULFILLMENT_STRATEGY,
            queryBuilderFactory = queryBuilderFactory,
        )
    }
}
