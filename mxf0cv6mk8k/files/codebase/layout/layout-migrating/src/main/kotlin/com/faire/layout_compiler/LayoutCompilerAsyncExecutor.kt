package com.faire.layout_compiler

import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import java.util.concurrent.ExecutorService

/**
 * Executor for async tasks in the layout compiler.
 */
@Singleton
class LayoutCompilerAsyncExecutor @Inject internal constructor(
    @Named("layout-compiler-async-executor") private val executor: ExecutorService,
) {
    fun execute(task: () -> Unit) {
        executor.submit {
            task()
        }
    }
}
