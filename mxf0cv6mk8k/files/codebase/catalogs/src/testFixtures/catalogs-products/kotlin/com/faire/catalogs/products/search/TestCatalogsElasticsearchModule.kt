package com.faire.catalogs.products.search

import com.faire.catalogs.products.search.service.CatalogsElasticsearchConfigKey.ELASTICSEARCH_BULK_INDEX_THREADPOOL_QUEUE_SIZE
import com.faire.catalogs.products.search.service.CatalogsElasticsearchConfigKey.ELASTICSEARCH_BULK_INDEX_THREADPOOL_SIZE
import com.faire.catalogs.search.CatalogsElasticsearchPrimaryClusterModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.search.elasticsearch.indexer.ElasticsearchSqsFailureRetryHandlerModule
import com.faire.vendor.elastic.elasticsearch.CoreTestElasticsearchModule
import com.faire.vendor.elastic.elasticsearch.client.TestElasticsearchClusterClientModule

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
object TestCatalogsElasticsearchModule : KAbstractModule() {
    override fun configure() {
        install(ElasticsearchSqsFailureRetryHandlerModule)

        install(
            CoreTestElasticsearchModule(
                indexingExecutorPoolSizeKey = ELASTICSEARCH_BULK_INDEX_THREADPOOL_SIZE,
                indexingExecutorPoolQueueSizeKey = ELASTICSEARCH_BULK_INDEX_THREADPOOL_QUEUE_SIZE,
            ),
        )

        install(TestElasticsearchClusterClientModule(CatalogsElasticsearchPrimaryClusterModule))
    }
}
