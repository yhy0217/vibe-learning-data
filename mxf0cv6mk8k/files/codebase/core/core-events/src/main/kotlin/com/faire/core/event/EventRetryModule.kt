package com.faire.core.event

import com.faire.common.Randoms
import com.faire.core.env.ConfigVars
import com.faire.core.executors.FaireExecutors
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides
import jakarta.inject.Singleton

/**
 * Provides event retry capabilities.
 */
class EventRetryModule : KAbstractModule() {
    override fun configure() {
        bind<EventRetryExecutor>().to<RealEventRetryExecutor>()
    }

    @Provides
    @Singleton
    internal fun provideInMemoryRetryStrategyFactory(
        faireExecutors: FaireExecutors,
        eventRetryExecutor: EventRetryExecutor,
        randoms: Randoms,
        configVars: ConfigVars,
    ): InMemoryRetryStrategy.Factory {
        return InMemoryRetryStrategy.Factory(
            faireExecutors = faireExecutors,
            eventRetryExecutor = eventRetryExecutor,
            randoms = randoms,
            configVars = configVars,
        )
    }
}
