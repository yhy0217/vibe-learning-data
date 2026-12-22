package com.faire.catalogs.products.search

import com.faire.catalogs.products.search.service.CatalogsElasticsearchConfigKey
import com.faire.catalogs.products.search.service.CatalogsElasticsearchConfigKey.ELASTICSEARCH_BULK_INDEX_THREADPOOL_QUEUE_SIZE
import com.faire.catalogs.products.search.service.CatalogsElasticsearchConfigKey.ELASTICSEARCH_BULK_INDEX_THREADPOOL_SIZE
import com.faire.core.misk.inject.KAbstractModule
import com.faire.search.elasticsearch.indexer.ElasticsearchSqsFailureRetryHandlerModule
import com.faire.vendor.elastic.elasticsearch.CoreElasticsearchModule

object CatalogsElasticsearchModule : KAbstractModule() {
    override fun configure() {
        install(ElasticsearchSqsFailureRetryHandlerModule)

        install(
            CoreElasticsearchModule<CatalogsElasticsearchConfigKey>(
                indexingExecutorPoolSizeKey = ELASTICSEARCH_BULK_INDEX_THREADPOOL_SIZE,
                indexingExecutorPoolQueueSizeKey = ELASTICSEARCH_BULK_INDEX_THREADPOOL_QUEUE_SIZE,
                installIndexerService = true,
            ),
        )
    }
}
