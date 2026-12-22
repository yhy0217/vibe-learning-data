package com.faire.layout_compiler

import com.faire.core.env.Env
import com.faire.core.executors.FaireExecutors
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.LayoutElementTokenType
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.LayoutSetting.LAYOUT_COMPILER_PRODUCER_GRAPH_THREAD_POOL_SIZE
import com.faire.layout.brand_page.ProductLeadTimeOverridesLoader
import com.faire.layout.brand_page.RealProductLeadTimeOverridesLoader
import com.faire.layout.page_template.LayoutPageTemplateModule
import com.faire.layout_compiler.brand_tiles.producers.LayoutBrandTileProducerGraph
import com.faire.layout_compiler.brand_tiles.producers.LayoutBrandTileProducerGraphImplementation
import com.faire.layout_compiler.layout_calculator.ActionScopedLayoutCalculatorContextProvider
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.layout_enrichment.ImageFanTilePopulator
import com.faire.layout_compiler.layout_enrichment.LayoutElementDataPopulator
import com.faire.layout_compiler.layout_enrichment.RealLayoutEntitiesProvider
import com.faire.layout_compiler.layout_enrichment.ShortcutImageFanTilePopulator
import com.faire.layout_compiler.producers.LayoutCompilerExecutor
import com.faire.layout_compiler.producers.ViewLayoutProducerGraph
import com.faire.layout_compiler.producers.ViewLayoutProducerGraphImplementation
import com.faire.settings.Settings
import com.google.inject.Provides
import com.google.inject.TypeLiteral
import com.google.inject.multibindings.OptionalBinder
import jakarta.inject.Named
import jakarta.inject.Singleton
import misk.scope.ActionScopedProviderModule
import java.util.concurrent.ExecutorService
import kotlin.reflect.KClass

object LayoutCompilerModule : KAbstractModule() {
    override fun configure() {
        bind<ViewLayoutProducerGraph>().to<ViewLayoutProducerGraphImplementation>()
        install(SharedLayoutCompilerModule)
        OptionalBinder.newOptionalBinder(binder(), ImageFanTilePopulator::class.java)
            .setBinding().to(ShortcutImageFanTilePopulator::class.java)
        install(LayoutPageTemplateModule)
        install(RecommenderDataGsonModule)
        install(object : ActionScopedProviderModule() {
            override fun configureProviders() {
                bindProvider(
                    type = object : TypeLiteral<LayoutCompilerContext>() {},
                    providerType = LayoutActionScopedLayoutCompilerContextProvider::class,
                )

                bindProvider(
                    type = object : TypeLiteral<LayoutCalculatorContext>() {},
                    providerType = ActionScopedLayoutCalculatorContextProvider::class,
                )
            }
        })

        newMapBinder<LayoutElementTokenType, LayoutElementDataPopulator>().apply {
            // TODO(alirezatag): add data populator bindings later
        }

        newMapBinder<KClass<out LayoutCompiler<*>>, ViewLayoutProducerGraph>()

        bind<LayoutBrandTileProducerGraph>().to<LayoutBrandTileProducerGraphImplementation>()
        bind<LayoutElementRefreshTracker>().to<RealLayoutElementRefreshTracker>()
        bind<LayoutEntitiesProvider>().to<RealLayoutEntitiesProvider>()
        bind<ProductLeadTimeOverridesLoader>().to<RealProductLeadTimeOverridesLoader>()
        bind<LayoutElementsAdapter>().to<RealLayoutElementsAdapter>()
    }

    @Provides
    @Singleton
    @LayoutCompilerExecutor
    internal fun provideLayoutCompilerExecutor(
        faireExecutors: FaireExecutors,
        settings: Settings,
    ): ExecutorService {
        val threadPoolSize = settings.get(LAYOUT_COMPILER_PRODUCER_GRAPH_THREAD_POOL_SIZE)
        return faireExecutors.newFixedThreadPool(
            executorServiceName = "layout-compiler-executor",
            threadPoolSize = threadPoolSize,
            maxThreadPoolQueueSize = threadPoolSize * 4,
            workRejectionPolicy = FaireExecutors.WorkRejectionPolicy.CALLER_RUNS,
        )
    }

    @Singleton
    @Provides
    @Named("layout-compiler-async-executor")
    internal fun providesLayoutCompilerAsyncExecutorService(
        faireExecutors: FaireExecutors,
        env: Env,
    ): ExecutorService {
        return if (env.isTest) {
            faireExecutors.newDirectExecutorService("layout-compiler-async-executor")
        } else {
            faireExecutors.newFixedThreadPool(
                executorServiceName = "layout-compiler-async-executor",
                threadPoolSize = 1,
                workRejectionPolicy = FaireExecutors.WorkRejectionPolicy.CALLER_RUNS,
            )
        }
    }
}
