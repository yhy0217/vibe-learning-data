package com.faire.catalogs.web_bridge.search

import com.faire.backfila.client.BackfillModule
import com.faire.catalogs.web_bridge.endpoint.SearchWebBridgeProductsAction
import com.faire.catalogs.web_bridge.search.sync.backfill.WebBridgeElasticsearchProductsBackfill
import com.faire.catalogs.web_bridge.task.WebBridgeElasticsearchIndexRebuildTask
import com.faire.common.DateTimes
import com.faire.core.misk.inject.KAbstractModule
import com.faire.search.elasticsearch.indexmanagement.ElasticsearchIndexRebuildModule
import com.faire.slack.SlackChannels
import com.faire.tasks.TaskConfiguration
import misk.web.WebActionModule

/**
 * Elasticsearch module for web bridge.
 *
 * Installs the SQS queue for async index updates, scheduled index rebuilds via the
 * state machine (alias swap, force merge, cluster health checks), and the search action.
 * The web bridge product index is registered via CatalogsElasticsearchPrimaryClusterModule
 * in the parent catalogs project.
 *
 * The SQS queue for [ElasticsearchIndexRebuildStateMachineJob] is already registered by
 * IndexedProductIndexerModule — the state machine queue is shared across all index types.
 */
object WebBridgeElasticsearchModule : KAbstractModule() {
    override fun configure() {
        install(WebBridgeElasticsearchCommonModule)
        install(WebActionModule.create<SearchWebBridgeProductsAction>())

        install(BackfillModule.create<WebBridgeElasticsearchProductsBackfill>())

        install(
            ElasticsearchIndexRebuildModule(
                backfillBatchSize = 50,
                backfillNumThreads = 16,
                backfillKClass = WebBridgeElasticsearchProductsBackfill::class,
                slackChannel = SlackChannels.SERVICE_CATALOGS,
                taskModule = TaskConfiguration.builder<WebBridgeElasticsearchIndexRebuildTask>()
                    .withCronSchedule("0 22 * * *", DateTimes.EASTERN_TIMEZONE)
                    .buildModule(),
            ),
        )
    }
}
