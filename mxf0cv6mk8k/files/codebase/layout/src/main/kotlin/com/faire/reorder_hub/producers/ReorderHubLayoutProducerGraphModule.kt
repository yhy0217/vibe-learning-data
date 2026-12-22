package com.faire.reorder_hub.producers

import com.faire.core.executors.FaireExecutors
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides
import jakarta.inject.Singleton
import java.util.concurrent.ExecutorService

private const val REORDER_HUB_LAYOUT_PRODUCER_GRAPH = "reorder-hub-layout-producer-graph"

internal object ReorderHubLayoutProducerGraphModule : KAbstractModule() {
    override fun configure() {
        bind<ReorderHubLayoutProducerGraph>().to<ReorderHubLayoutProducerGraphImplementation>()
    }

    @Provides
    @Singleton
    @ReorderHubLayoutProducerGraphExecutor
    fun provideReorderHubLayoutProducerGraphExecutor(faireExecutors: FaireExecutors): ExecutorService {
        return faireExecutors.newVirtualThreadPerTaskExecutor(REORDER_HUB_LAYOUT_PRODUCER_GRAPH)
    }
}
