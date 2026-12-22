package com.faire.catalogs.web_bridge.search

import com.faire.catalogs.web_bridge.api.jobs.WebBridgeProductSearchIndexUpdateJob
import com.faire.catalogs.web_bridge.search.sync.WebBridgeProductSearchIndexUpdateJobHandler
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.search.elasticsearch.indexer.ElasticsearchSqsFailureRetryHandlerModule

/**
 * Shared module for web bridge Elasticsearch infrastructure.
 *
 * Configures the SQS queue for index update jobs and failure retry handling.
 */
object WebBridgeElasticsearchCommonModule : KAbstractModule() {
    override fun configure() {
        install(
            AmazonSqsQueueConfig
                .builder<WebBridgeProductSearchIndexUpdateJob>()
                .queueName("web-bridge-product-search-index-update")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<WebBridgeProductSearchIndexUpdateJobHandler>()
                .consumersPerWorker(3)
                .buildModule(),
        )
        install(ElasticsearchSqsFailureRetryHandlerModule)
    }
}
