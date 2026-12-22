package com.faire.search_suggestions.producers

import com.faire.core.env.Env
import com.faire.core.executors.FaireExecutors
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.LayoutServiceSetting.LAYOUT_SEARCH_SUGGESTIONS_EMPTY_PAGE_THREAD_POOL_SIZE
import com.faire.settings.Settings
import com.google.inject.Provides
import jakarta.inject.Singleton
import java.util.concurrent.ExecutorService

private const val LAYOUT_SEARCH_SUGGESTIONS_EMPTY_PAGE_PRODUCER_THREAD_PREFIX =
    "layout-search-suggestions-empty-page-producer"

internal object SearchSuggestionsEmptyPageProducerModule : KAbstractModule() {
    override fun configure() {
        bind<SearchSuggestionsEmptyPageComponentsProducerGraph>()
            .to<SearchSuggestionsEmptyPageComponentsProducerGraphImplementation>()
    }

    @Provides
    @SearchSuggestionsEmptyPageExecutor
    @Singleton
    fun provideSearchSuggestionsEmptyPageExecutor(
        faireExecutors: FaireExecutors,
        env: Env,
        settings: Settings,
    ): ExecutorService {
        val threadPoolSize = settings.get(LAYOUT_SEARCH_SUGGESTIONS_EMPTY_PAGE_THREAD_POOL_SIZE)
        return if (env.isTest) {
            faireExecutors.newDirectExecutorService(LAYOUT_SEARCH_SUGGESTIONS_EMPTY_PAGE_PRODUCER_THREAD_PREFIX)
        } else {
            faireExecutors.newFixedThreadPool(
                executorServiceName = LAYOUT_SEARCH_SUGGESTIONS_EMPTY_PAGE_PRODUCER_THREAD_PREFIX,
                threadPoolSize = threadPoolSize,
                maxThreadPoolQueueSize = threadPoolSize,
                workRejectionPolicy = FaireExecutors.WorkRejectionPolicy.CALLER_RUNS,
            )
        }
    }
}
