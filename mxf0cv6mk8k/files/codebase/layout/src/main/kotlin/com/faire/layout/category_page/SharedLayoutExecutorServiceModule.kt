package com.faire.layout.category_page

import com.faire.core.executors.FaireExecutors
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides
import jakarta.inject.Singleton
import java.util.concurrent.ExecutorService

object SharedLayoutExecutorServiceModule : KAbstractModule() {

    @Singleton
    @Provides
    @ForCatNavInteractionRecorder
    internal fun providesCatNavInteractionRecorderExecutorService(
        faireExecutors: FaireExecutors,
    ): ExecutorService {
        return faireExecutors.newFixedThreadPool(
            executorServiceName = "product-cat-nav-api-interaction-recorder",
            threadPoolSize = 16,
            maxThreadPoolQueueSize = 16,
            workRejectionPolicy = FaireExecutors.WorkRejectionPolicy.CALLER_RUNS,
        )
    }
}
