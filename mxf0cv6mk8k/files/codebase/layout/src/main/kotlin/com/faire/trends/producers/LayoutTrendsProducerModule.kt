package com.faire.trends.producers

import com.faire.core.env.Env
import com.faire.core.executors.FaireExecutors
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides
import jakarta.inject.Singleton
import java.util.concurrent.ExecutorService

private const val TREND_DETAILS_PAGE_PRODUCER_GRAPH_EXECUTOR = "trend-details-page-producer-graph"

internal object LayoutTrendsProducerModule : KAbstractModule() {
    override fun configure() {
        bind<TrendDetailsLayoutProducerGraph>().to<TrendDetailsLayoutProducerGraphImplementation>()
    }

    @Provides
    @TrendDetailsPageProducerGraphExecutor
    @Singleton
    fun provideTrendDetailsPageProducerGraphExecutor(
        faireExecutors: FaireExecutors,
        env: Env,
    ): ExecutorService {
        return if (env.isTest) {
            faireExecutors.newDirectExecutorService(TREND_DETAILS_PAGE_PRODUCER_GRAPH_EXECUTOR)
        } else {
            faireExecutors.newVirtualThreadPerTaskExecutor("$TREND_DETAILS_PAGE_PRODUCER_GRAPH_EXECUTOR-")
        }
    }
}
