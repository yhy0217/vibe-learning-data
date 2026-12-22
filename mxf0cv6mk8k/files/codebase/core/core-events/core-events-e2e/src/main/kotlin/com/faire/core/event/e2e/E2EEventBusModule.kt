package com.faire.core.event.e2e

import com.faire.core.env.ConfigVars
import com.faire.core.event.EventBus
import com.faire.core.event.e2e.E2EEventBusConfigKey.E2E_EVENT_BUS_THREAD_POOL_SIZE
import com.faire.core.event.e2e.publishing.RealE2EEventServicePublisherModule
import com.faire.core.executors.FaireExecutors
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides
import jakarta.inject.Qualifier
import jakarta.inject.Singleton
import java.util.concurrent.ScheduledExecutorService

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
internal annotation class ForE2EEventBus

/**
 * Module for [RealE2EEventBus] (all services).
 *
 * @see com.faire.core.event.e2e.misk.MiskE2EEventsModule
 */
object E2EEventBusModule : KAbstractModule() {
    override fun configure() {
        install(ActionScopedE2EEventConsumptionFutureCollectorModule)
        install(RealE2EEventServicePublisherModule)

        bind<EventBus>().to<E2EEventBus>()
        bind<E2EEventBus>().to<RealE2EEventBus>()
    }

    @Provides
    @Singleton
    @ForE2EEventBus
    internal fun provideE2EEventBusSchedulingExecutor(
        faireExecutors: FaireExecutors,
        configVars: ConfigVars,
    ): ScheduledExecutorService = faireExecutors.newScheduledThreadPool(
        executorServiceName = "e2e-event-scheduling",
        threadPoolSize = configVars.getInt(E2E_EVENT_BUS_THREAD_POOL_SIZE),
    )
}
