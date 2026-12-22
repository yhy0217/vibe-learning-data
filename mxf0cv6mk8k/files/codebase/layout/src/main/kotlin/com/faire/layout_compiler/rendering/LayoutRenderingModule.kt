package com.faire.layout_compiler.rendering

import com.faire.core.env.ConfigVars
import com.faire.core.env.Env
import com.faire.core.executors.FaireExecutors
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.LayoutConfigKey
import com.google.inject.Provides
import jakarta.inject.Singleton
import java.util.concurrent.ExecutorService

private const val PRODUCT_TILE_RENDERING_EXECUTOR_NAME = "layout-product-tile-rendering-executor"

internal object LayoutRenderingModule : KAbstractModule() {
    override fun configure() {
        bind<RenderableProductTileGraph>().to<RenderableProductTileGraphImplementation>()
    }

    @Provides
    @LayoutRenderingExecutor
    @Singleton
    fun provideLayoutTileRenderingExecutor(
        faireExecutors: FaireExecutors,
        configVars: ConfigVars,
        env: Env,
    ): ExecutorService {
        return if (env.isTest) {
            faireExecutors.newDirectExecutorService(PRODUCT_TILE_RENDERING_EXECUTOR_NAME)
        } else {
            val threadPoolSize = configVars.getInt(LayoutConfigKey.LAYOUT_TILE_RENDERING_THREAD_POOL_SIZE)
            faireExecutors.newFixedThreadPool(
                executorServiceName = PRODUCT_TILE_RENDERING_EXECUTOR_NAME,
                threadPoolSize = threadPoolSize,
                maxThreadPoolQueueSize = threadPoolSize * 8,
                workRejectionPolicy = FaireExecutors.WorkRejectionPolicy.CALLER_RUNS,
            )
        }
    }
}
