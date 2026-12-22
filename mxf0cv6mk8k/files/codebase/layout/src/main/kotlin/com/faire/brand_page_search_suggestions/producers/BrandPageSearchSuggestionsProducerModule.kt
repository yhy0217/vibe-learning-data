package com.faire.brand_page_search_suggestions.producers

import com.faire.core.executors.FaireExecutors
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides
import jakarta.inject.Singleton
import java.util.concurrent.ExecutorService

internal object BrandPageSearchSuggestionsProducerModule : KAbstractModule() {
    override fun configure() {
        bind<BrandPageSearchSuggestionsProducerGraph>()
            .to<BrandPageSearchSuggestionsProducerGraphImplementation>()
    }

    @Provides
    @BrandPageSearchSuggestionsExecutor
    @Singleton
    fun provideBrandPageSearchSuggestionsExecutor(
        faireExecutors: FaireExecutors,
    ): ExecutorService {
        return faireExecutors.newVirtualThreadPerTaskExecutor("layout-brand-page-search-suggestions-producer")
    }
}
