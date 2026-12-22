package com.faire.layout_compiler

import com.faire.core.env.ConfigVars
import com.faire.core.env.Env
import com.faire.core.executors.FaireExecutors
import com.faire.core.misk.inject.KAbstractModule
import com.faire.enrichment.products.SearchContainerVerticalImageChecker
import com.faire.enrichment.products.producers.ActionScopedColorFilterKeysProviderModule
import com.faire.enrichment.products.producers.ActionScopedEnglishQueryProviderModule
import com.faire.enrichment.search.CategoryRedirectCache
import com.faire.layout.LayoutConfigKey
import com.faire.layout_compiler.product_tiles.LayoutRpcProductTileDataWithBrandsProducerGraph
import com.faire.layout_compiler.product_tiles.LayoutRpcProductTileDataWithBrandsProducerGraphImplementation
import com.faire.layout_compiler.product_tiles.enrichment.ProductTileEnrichmentProducerGraph
import com.faire.layout_compiler.product_tiles.enrichment.ProductTileEnrichmentProducerGraphImplementation
import com.faire.product_listing_quality.decision.ProductContentDecisionModule
import com.faire.search.LayoutCategoryRedirectCache
import com.google.inject.Provides
import jakarta.inject.Singleton
import java.util.concurrent.ExecutorService

private const val LEAN_PRODUCT_TILE_WITH_BRANDS_PRODUCER_THREAD_PREFIX = "layout-lean-product-tile-with-brands-executor"

internal object LayoutEnrichmentModule : KAbstractModule() {
    override fun configure() {
        install(ActionScopedEnglishQueryProviderModule)
        install(ActionScopedColorFilterKeysProviderModule)
        install(ProductContentDecisionModule)
        bind<CategoryRedirectCache>().to<LayoutCategoryRedirectCache>()
        bind<SearchContainerVerticalImageChecker>()
        bind<LayoutRpcProductTileDataWithBrandsProducerGraph>()
            .to<LayoutRpcProductTileDataWithBrandsProducerGraphImplementation>()
        bind<ProductTileEnrichmentProducerGraph>().to<ProductTileEnrichmentProducerGraphImplementation>()
    }

    @Provides
    @LayoutEnrichmentExecutor
    @Singleton
    fun provideLayoutTileEnrichmentExecutor(
        faireExecutors: FaireExecutors,
        configVars: ConfigVars,
        env: Env,
    ): ExecutorService {
        return if (env.isTest) {
            faireExecutors.newDirectExecutorService(LEAN_PRODUCT_TILE_WITH_BRANDS_PRODUCER_THREAD_PREFIX)
        } else {
            val threadPoolSize = configVars.getInt(LayoutConfigKey.LAYOUT_TILE_ENRICHMENT_THREAD_POOL_SIZE)
            faireExecutors.newFixedThreadPool(
                executorServiceName = LEAN_PRODUCT_TILE_WITH_BRANDS_PRODUCER_THREAD_PREFIX,
                threadPoolSize = threadPoolSize,
                maxThreadPoolQueueSize = threadPoolSize * 8,
                workRejectionPolicy = FaireExecutors.WorkRejectionPolicy.CALLER_RUNS,
            )
        }
    }
}
