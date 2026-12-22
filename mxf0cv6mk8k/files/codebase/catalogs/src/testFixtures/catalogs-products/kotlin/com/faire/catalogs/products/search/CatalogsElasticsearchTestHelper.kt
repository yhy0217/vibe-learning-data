package com.faire.catalogs.products.search

import com.faire.catalogs.products.search.indexer.IndexRefreshMode
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest
import com.faire.catalogs.products.search.indexer.service.CatalogsBrandProductSearchIndexRefresher
import com.faire.catalogs.products.search.indexer.writer.service.BrandProductSearchIndexElasticsearchWriterWithMetrics
import com.faire.catalogs.products.search.query.service.CatalogsElasticsearchRequestBuilder
import com.faire.catalogs.products.search.query.service.CatalogsElasticsearchSearcher
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.common.toToken
import com.faire.core.time.Clock
import com.faire.proto.data.Product
import com.faire.proto.search.RetrievalIntent
import com.faire.proto.search.RetrievalPurpose
import com.faire.proto.search.RetrievalStrategy
import com.faire.proto.search.RetrievalTarget
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchHitsSearchRequest
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchHitsSearchResponse.Hit
import com.faire.vendor.elastic.elasticsearch.queries.ElasticsearchQuery
import com.faire.vendor.elastic.elasticsearch.queries.ElasticsearchQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CatalogsElasticsearchTestHelper @Inject constructor(
    private val elasticsearchRequestBuilder: CatalogsElasticsearchRequestBuilder,
    private val elasticsearchProductSearcher: CatalogsElasticsearchSearcher,
    private val catalogsBrandProductSearchIndexRefresher: CatalogsBrandProductSearchIndexRefresher,
    private val brandProductSearchIndexElasticsearchWriter: BrandProductSearchIndexElasticsearchWriterWithMetrics,
    private val elasticsearchQueryBuilderFactory: ElasticsearchQueryBuilder.Factory,
    private val clock: Clock,
) {
    fun searchProducts(
        size: Int = 10,
    ): List<Hit<IndexedProduct>> {
        return elasticsearchProductSearcher.search(
            elasticsearchRequestBuilder.getHitRequest(
                size = size,
                queryBuilder = elasticsearchQueryBuilderFactory.create().matchAll(),
                documentClass = IndexedProduct::class,
            ),
            retrievalIntent = RetrievalIntent(
                purpose = RetrievalPurpose.PRODUCT_SEARCH,
                strategy = RetrievalStrategy.PRIMARY,
                target = RetrievalTarget.RESULTS,
            ),
        ).hits.toList()
    }

    /**
     * Creates a search request that can be used to fetch product hits from Elasticsearch.
     *
     * Note: this query will only return the IDs and scores of the products.
     */
    fun getProductHitsRequest(
        mainQueryBuilder: ElasticsearchQuery<*>,
        size: Int = 10,
        filter: ElasticsearchQueryBuilder? = null,
    ): ElasticsearchHitsSearchRequest<Unit> {
        return elasticsearchRequestBuilder.getHitRequest(
            size = size,
            queryBuilder = mainQueryBuilder,
            documentClass = Unit::class,
            sourceFieldsToInclude = listOf(),
            postFilter = filter,
        )
    }

    // Temporary function to index a product in Elasticsearch until we have a proper indexing mechanism in place.
    fun indexProducts(products: List<Product>) {
        val currentTimeMillis = clock.currentTimeMillis()
        catalogsBrandProductSearchIndexRefresher.refreshIndexes(
            requests = products.map { product ->
                IndexUpdateRequest.of(
                    productToken = product.token!!.toToken(),
                    eventTimestampMillis = currentTimeMillis,
                    IndexUpdateRequest.UpdateScope.FULL,
                )
            },
            eventTimestampMillis = currentTimeMillis,
            jobProcessingStartTimeMillis = currentTimeMillis,
            mode = IndexRefreshMode.ASYNC,
        )
        brandProductSearchIndexElasticsearchWriter.refreshIndex()
    }
}
