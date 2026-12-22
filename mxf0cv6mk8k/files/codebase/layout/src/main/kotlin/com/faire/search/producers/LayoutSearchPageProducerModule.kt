package com.faire.search.producers

import com.faire.core.env.Env
import com.faire.core.executors.FaireExecutors
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.LayoutServiceSetting.LAYOUT_SEARCH_PAGE_FILTERED_COMPONENTS_THREAD_POOL_SIZE
import com.faire.layout.LayoutServiceSetting.LAYOUT_SEARCH_PAGE_PRODUCT_TILES_THREAD_POOL_SIZE
import com.faire.layout.LayoutServiceSetting.MISSION_EXECUTION_THREAD_POOL_SIZE
import com.faire.settings.Settings
import com.google.inject.Provides
import jakarta.inject.Singleton
import java.util.concurrent.ExecutorService

private const val LAYOUT_SEARCH_PAGE_FILTERED_COMPONENTS_PRODUCER_THREAD_PREFIX =
    "layout-search-page-filtered-components-producer"

private const val LAYOUT_SEARCH_PAGE_PRODUCT_TILES_PRODUCER_THREAD_PREFIX =
    "layout-search-page-product-tiles-producer"

private const val MISSION_EXECUTION_PRODUCER_THREAD_PREFIX =
    "mission-execution-producer"

internal object LayoutSearchPageProducerModule : KAbstractModule() {
    override fun configure() {
        bind<MissionExecutionProducerGraph>().to<MissionExecutionProducerGraphImplementation>()
        bind<MissionSearchProducerGraph>().to<MissionSearchProducerGraphImplementation>()
        bind<SearchPageFilteredComponentsProducerGraph>().to<SearchPageFilteredComponentsProducerGraphImplementation>()
        bind<SearchPageFilteredComponentsSduiV2ProducerGraph>()
            .to<SearchPageFilteredComponentsSduiV2ProducerGraphImplementation>()
        bind<SearchPageProductTilesProducerGraph>().to<SearchPageProductTilesProducerGraphImplementation>()
    }

    @Provides
    @SearchPageSDUIFilteredComponentsExecutor
    @Singleton
    fun provideSearchPageSDUIFilteredComponentsExecutor(
        faireExecutors: FaireExecutors,
        env: Env,
        settings: Settings,
    ): ExecutorService {
        val threadPoolSize = settings.get(LAYOUT_SEARCH_PAGE_FILTERED_COMPONENTS_THREAD_POOL_SIZE)
        return if (env.isTest) {
            faireExecutors.newDirectExecutorService(LAYOUT_SEARCH_PAGE_FILTERED_COMPONENTS_PRODUCER_THREAD_PREFIX)
        } else {
            faireExecutors.newFixedThreadPool(
                executorServiceName = LAYOUT_SEARCH_PAGE_FILTERED_COMPONENTS_PRODUCER_THREAD_PREFIX,
                threadPoolSize = threadPoolSize,
                maxThreadPoolQueueSize = threadPoolSize,
                workRejectionPolicy = FaireExecutors.WorkRejectionPolicy.CALLER_RUNS,
            )
        }
    }

    @Provides
    @SearchPageProductTilesExecutor
    @Singleton
    fun provideSearchPageProductTilesExecutor(
        faireExecutors: FaireExecutors,
        env: Env,
        settings: Settings,
    ): ExecutorService {
        val threadPoolSize = settings.get(LAYOUT_SEARCH_PAGE_PRODUCT_TILES_THREAD_POOL_SIZE)
        return if (env.isTest) {
            faireExecutors.newDirectExecutorService(LAYOUT_SEARCH_PAGE_PRODUCT_TILES_PRODUCER_THREAD_PREFIX)
        } else {
            faireExecutors.newFixedThreadPool(
                executorServiceName = LAYOUT_SEARCH_PAGE_PRODUCT_TILES_PRODUCER_THREAD_PREFIX,
                threadPoolSize = threadPoolSize,
                maxThreadPoolQueueSize = threadPoolSize,
                workRejectionPolicy = FaireExecutors.WorkRejectionPolicy.CALLER_RUNS,
            )
        }
    }

    @Provides
    @MissionExecutionExecutor
    @Singleton
    fun provideMissionExecutionExecutor(
        faireExecutors: FaireExecutors,
        env: Env,
        settings: Settings,
    ): ExecutorService {
        val threadPoolSize = settings.get(MISSION_EXECUTION_THREAD_POOL_SIZE)
        return if (env.isTest) {
            faireExecutors.newDirectExecutorService(MISSION_EXECUTION_PRODUCER_THREAD_PREFIX)
        } else {
            faireExecutors.newFixedThreadPool(
                executorServiceName = MISSION_EXECUTION_PRODUCER_THREAD_PREFIX,
                threadPoolSize = threadPoolSize,
                maxThreadPoolQueueSize = threadPoolSize,
                workRejectionPolicy = FaireExecutors.WorkRejectionPolicy.CALLER_RUNS,
            )
        }
    }
}
