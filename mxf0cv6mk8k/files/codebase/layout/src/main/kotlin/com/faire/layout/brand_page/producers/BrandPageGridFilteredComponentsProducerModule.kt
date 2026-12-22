package com.faire.layout.brand_page.producers

import com.faire.core.executors.FaireExecutors
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.brand_page.BrandPageFeedLayoutCompiler
import com.faire.layout.brand_page.BrandPageLayoutCompiler
import com.faire.layout.brand_page.BrandPageTrieWarmupExecutor
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.producers.ViewLayoutProducerGraph
import com.faire.search.BrandProductTypeaheadTrieClientModule
import com.google.inject.Provides
import jakarta.inject.Singleton
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import kotlin.reflect.KClass

private const val BRAND_PAGE_GRID_GRAPH = "brand-page-grid-graph"
private const val TRIE_WARMUP_THREAD_POOL_SIZE = 4
private const val TRIE_WARMUP_MAX_QUEUE_SIZE = 128

internal object BrandPageGridFilteredComponentsProducerModule : KAbstractModule() {
    override fun configure() {
        install(BrandProductTypeaheadTrieClientModule)
        bind<BrandPageGridFilteredComponentsProducerGraph>()
            .to<BrandPageGridFilteredComponentsProducerGraphImplementation>()
        newMapBinder<KClass<out LayoutCompiler<*>>, ViewLayoutProducerGraph>().apply {
            addBinding(BrandPageLayoutCompiler::class).to<BrandPageViewLayoutProducerGraphImplementation>()
            addBinding(BrandPageFeedLayoutCompiler::class).to<BrandPageFeedViewLayoutProducerGraphImplementation>()
        }
    }

    @Provides
    @Singleton
    @BrandPageTrieWarmupExecutor
    fun provideTrieWarmupExecutor(faireExecutors: FaireExecutors): Executor {
        return faireExecutors.newNonContextPropagatingFixedThreadPool(
            executorServiceName = "brand-page-trie-warmup",
            threadPoolSize = TRIE_WARMUP_THREAD_POOL_SIZE,
            maxThreadPoolQueueSize = TRIE_WARMUP_MAX_QUEUE_SIZE,
        )
    }

    @Provides
    @Singleton
    @BrandPageGridGraphExecutor
    fun provideBrandPageGridGraphExecutor(faireExecutors: FaireExecutors): ExecutorService {
        return faireExecutors.newVirtualThreadPerTaskExecutor(BRAND_PAGE_GRID_GRAPH)
    }
}
