package com.faire.layout_compiler.rendering

import com.faire.core.env.ConfigVars
import com.faire.core.env.Env
import com.faire.core.env.FakeEnv
import com.faire.core.executors.FaireExecutors
import com.faire.core.executors.ResizeableExecutorService
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutConfigKey
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.ExecutorService

private const val EXECUTOR_NAME = "layout-product-tile-rendering-executor"
private const val THREAD_POOL_SIZE = 20

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class LayoutRenderingModuleTest {
    private val faireExecutors = mockk<FaireExecutors>()
    private val configVars = mockk<ConfigVars>()

    @Test
    fun `provideLayoutTileRenderingExecutor - runs work on the calling thread in tests`() {
        val directExecutor = mockk<ExecutorService>()
        every { faireExecutors.newDirectExecutorService(EXECUTOR_NAME) } returns directExecutor

        val result = provideExecutor(FakeEnv(name = Env.TEST))

        assertThat(result).isSameAs(directExecutor)
    }

    @Test
    fun `provideLayoutTileRenderingExecutor - sizes the pool from config and runs rejected work on the caller`() {
        val pool = mockk<ResizeableExecutorService>()
        every { configVars.getInt(LayoutConfigKey.LAYOUT_TILE_RENDERING_THREAD_POOL_SIZE) } returns THREAD_POOL_SIZE
        every {
            faireExecutors.newFixedThreadPool(
                executorServiceName = EXECUTOR_NAME,
                threadPoolSize = THREAD_POOL_SIZE,
                maxThreadPoolQueueSize = THREAD_POOL_SIZE * 8,
                workRejectionPolicy = FaireExecutors.WorkRejectionPolicy.CALLER_RUNS,
            )
        } returns pool

        val result = provideExecutor(FakeEnv(name = Env.PRODUCTION))

        assertThat(result).isSameAs(pool)
    }

    private fun provideExecutor(env: Env): ExecutorService {
        return LayoutRenderingModule.provideLayoutTileRenderingExecutor(
            faireExecutors = faireExecutors,
            configVars = configVars,
            env = env,
        )
    }
}
