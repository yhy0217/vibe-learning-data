package com.faire.catalogs.products.perftest

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.search.TestCatalogsRealIndexerModule
import com.faire.catalogs.products.search.service.CatalogsElasticsearchConfigKey
import com.faire.catalogs.products.search.service.CatalogsElasticsearchConfigKey.ELASTICSEARCH_BULK_INDEX_THREADPOOL_QUEUE_SIZE
import com.faire.catalogs.products.search.service.CatalogsElasticsearchConfigKey.ELASTICSEARCH_BULK_INDEX_THREADPOOL_SIZE
import com.faire.catalogs.products.search.service.CatalogsElasticsearchSecretConfigKey
import com.faire.catalogs.search.CatalogsElasticsearchPrimaryClusterModule
import com.faire.cluster.leasing.NoopLeaseModule
import com.faire.core.env.ContainerType
import com.faire.core.jobqueue.TestTicketedJobModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsTestModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.search.elasticsearch.indexer.ElasticsearchSqsFailureRetryHandlerModule
import com.faire.test.throwingProxy
import com.faire.vendor.elastic.elasticsearch.CoreTestElasticsearchModule
import com.faire.vendor.elastic.elasticsearch.client.AbstractElasticsearchClusterClientModule
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchClient
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchIndexModule
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchManagementClient
import com.google.inject.Provider
import com.google.inject.util.Modules
import misk.inject.ReusableTestModule

/**
 * Runs catalogs-web the way it runs in production, up to its external dependencies. SQL goes to CockroachDB, while
 * SQS publishes and Elasticsearch writes go to in-memory stand-ins, so a save pays for everything it does before a
 * request leaves the process. Products are indexed by the real indexer.
 */
object ProductSavePerfTestModule : ReusableTestModule() {
    override fun configure() {
        install(
            Modules.override(TestCatalogsAppModule).with(
                Modules.override(RealJobPathModule).with(SqsPublishRecorderModule),
                WebContainerModule,
                TestCatalogsRealIndexerModule,
                InMemoryElasticsearchModule,
            ),
        )
        install(SqlRecorderModule)
    }
}

private object RealJobPathModule : KAbstractModule() {
    override fun configure() {
        install(AmazonSqsTestModule(testJobConfigs = listOf()))
        install(TestTicketedJobModule)
        install(NoopLeaseModule)
    }
}

/** Runs the harness as a web container, so settings scoped to web containers resolve as they do in production. */
private object WebContainerModule : KAbstractModule() {
    override fun configure() {
        bind<ContainerType>().toInstance(ContainerType.WEB_SERVER)
    }
}

/** Sends the indexer's writes to [InMemoryElasticsearch] and times them with [ElasticsearchWriteRecorder]. */
private object InMemoryElasticsearchModule : KAbstractModule() {
    override fun configure() {
        install(ElasticsearchSqsFailureRetryHandlerModule)
        install(
            Modules.override(
                CoreTestElasticsearchModule(
                    indexingExecutorPoolSizeKey = ELASTICSEARCH_BULK_INDEX_THREADPOOL_SIZE,
                    indexingExecutorPoolQueueSizeKey = ELASTICSEARCH_BULK_INDEX_THREADPOOL_QUEUE_SIZE,
                ),
            ).with(ElasticsearchWriteRecorderModule),
        )
        install(InMemoryPrimaryClusterModule)
    }
}

/** Catalogs-web's primary cluster with its indexes, managed through [InMemoryElasticsearch]. Searching it fails. */
private object InMemoryPrimaryClusterModule :
    AbstractElasticsearchClusterClientModule<CatalogsElasticsearchConfigKey, CatalogsElasticsearchSecretConfigKey>(
        clusterName = CatalogsElasticsearchPrimaryClusterModule.clusterName,
        clusterUrlKey = CatalogsElasticsearchPrimaryClusterModule.clusterUrlKey,
        usernameKey = CatalogsElasticsearchPrimaryClusterModule.usernameKey,
        passwordKey = CatalogsElasticsearchPrimaryClusterModule.passwordKey,
        fallbackPasswordKey = CatalogsElasticsearchPrimaryClusterModule.fallbackPasswordKey,
        annotation = CatalogsElasticsearchPrimaryClusterModule.annotation,
    ) {
    override fun getElasticsearchClientProvider(): Provider<ElasticsearchClient> =
        Provider { throwingProxy<ElasticsearchClient>() }

    override fun getElasticsearchManagementClientProvider(): Provider<ElasticsearchManagementClient> {
        val inMemoryElasticsearch = getProvider<InMemoryElasticsearch>()
        return Provider { inMemoryElasticsearch.get() }
    }

    override fun getIndexModules(): List<ElasticsearchIndexModule> =
        CatalogsElasticsearchPrimaryClusterModule.getIndexModules()
}
