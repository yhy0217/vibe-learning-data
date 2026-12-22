package com.faire.core.event.e2e.publishing

import com.faire.core.env.ConfigVars
import com.faire.core.event.e2e.E2EEventBusConfigKey.E2E_EVENT_BUS_QUEUE_SIZE
import com.faire.core.event.e2e.E2EEventBusConfigKey.E2E_EVENT_BUS_THREAD_POOL_SIZE
import com.faire.core.executors.FaireExecutors
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides
import jakarta.inject.Qualifier
import jakarta.inject.Singleton
import java.util.concurrent.ExecutorService

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
internal annotation class ForE2EEventServicePublisher

internal object RealE2EEventServicePublisherModule : KAbstractModule() {
    override fun configure() {
        bind<E2EEventServiceEventPublisher>().to<RealE2EEventServiceEventPublisher>()
    }

    @Provides
    @Singleton
    @ForE2EEventServicePublisher
    internal fun providesE2EEventBusExecutorService(
        faireExecutors: FaireExecutors,
        configVars: ConfigVars,
    ): ExecutorService {
        return faireExecutors.newFixedThreadPool(
            executorServiceName = "e2e-event-bus",
            threadPoolSize = configVars.getInt(E2E_EVENT_BUS_THREAD_POOL_SIZE),
            maxThreadPoolQueueSize = configVars.getInt(E2E_EVENT_BUS_QUEUE_SIZE),
        )
    }
}
