package com.faire.search_suggestions.producers.typeahead

import com.faire.core.env.Env
import com.faire.core.executors.FaireExecutors
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.LayoutServiceSetting.LAYOUT_TYPEAHEAD_SEARCH_SUGGESTIONS_THREAD_POOL_SIZE
import com.faire.settings.Settings
import com.google.inject.Provides
import jakarta.inject.Singleton
import java.util.concurrent.ExecutorService

private const val LAYOUT_TYPEAHEAD_SEARCH_SUGGESTIONS_PRODUCER_THREAD_PREFIX =
    "layout-typeahead-search-suggestions-producer"

internal object TypeaheadSearchSuggestionsProducerModule : KAbstractModule() {
    override fun configure() {
        bind<TypeaheadSearchSuggestionsProducerGraph>()
            .to<TypeaheadSearchSuggestionsProducerGraphImplementation>()
        bind<EmptyStateSearchSuggestionsProducerGraph>()
            .to<EmptyStateSearchSuggestionsProducerGraphImplementation>()
    }

    @Provides
    @TypeaheadSearchSuggestionsExecutor
    @Singleton
    fun provideTypeaheadSearchSuggestionsExecutor(
        faireExecutors: FaireExecutors,
        env: Env,
        settings: Settings,
    ): ExecutorService {
        val threadPoolSize = settings.get(LAYOUT_TYPEAHEAD_SEARCH_SUGGESTIONS_THREAD_POOL_SIZE)
        return if (env.isTest) {
            faireExecutors.newDirectExecutorService(LAYOUT_TYPEAHEAD_SEARCH_SUGGESTIONS_PRODUCER_THREAD_PREFIX)
        } else {
            faireExecutors.newFixedThreadPool(
                executorServiceName = LAYOUT_TYPEAHEAD_SEARCH_SUGGESTIONS_PRODUCER_THREAD_PREFIX,
                threadPoolSize = threadPoolSize,
                maxThreadPoolQueueSize = threadPoolSize,
                workRejectionPolicy = FaireExecutors.WorkRejectionPolicy.CALLER_RUNS,
            )
        }
    }
}
