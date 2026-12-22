package com.faire.seo.producers

import com.faire.core.executors.FaireExecutors
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.LayoutServiceSetting.LAYOUT_FILTER_SECTIONS_TITLE_EXECUTOR_THREAD_POOL_SIZE
import com.faire.seo.support.CoreSeoSettings.FILTERED_PRODUCT_GRIDS_EXECUTOR_THREAD_POOL_SIZE
import com.faire.settings.Settings
import com.google.inject.Provides
import jakarta.inject.Singleton
import java.util.concurrent.ExecutorService

object LayoutSEOProducersModule : KAbstractModule() {
    override fun configure() {
        bind<FilterSectionsTitleProducerGraph>().to<FilterSectionsTitleProducerGraphImplementation>()
        bind<FilteredProductGridsProducerGraph>().to<FilteredProductGridsProducerGraphImplementation>()
    }

    @Singleton
    @Provides
    @FilterSectionsTitleExecutor
    internal fun provideFilterSectionsTitleExecutorService(
        faireExecutors: FaireExecutors,
        settings: Settings,
    ): ExecutorService {
        val executorName = "filter-sections-title-graph-executor"
        val threadPoolSize = settings.get(LAYOUT_FILTER_SECTIONS_TITLE_EXECUTOR_THREAD_POOL_SIZE)
        return faireExecutors.newFixedThreadPool(
            executorServiceName = executorName,
            threadPoolSize = threadPoolSize,
            maxThreadPoolQueueSize = threadPoolSize,
            workRejectionPolicy = FaireExecutors.WorkRejectionPolicy.CALLER_RUNS,
        )
    }

    @Singleton
    @Provides
    @FilteredProductGridsExecutor
    internal fun provideFilteredProductExecutorService(
        faireExecutors: FaireExecutors,
        settings: Settings,
    ): ExecutorService {
        val executorName = "filtered-product-grids-graph-executor"
        val threadPoolSize = settings.get(FILTERED_PRODUCT_GRIDS_EXECUTOR_THREAD_POOL_SIZE)

        return faireExecutors.newFixedThreadPool(
            executorServiceName = executorName,
            threadPoolSize = threadPoolSize,
            maxThreadPoolQueueSize = threadPoolSize,
            workRejectionPolicy = FaireExecutors.WorkRejectionPolicy.CALLER_RUNS,
        )
    }
}
