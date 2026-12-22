package com.faire.core.jobqueue

import com.faire.core.jobqueue.amazonsqs.ForSqsConsumers
import com.faire.core.jobqueue.amazonsqs.JobQueueEmptyMapBindingsModule
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides
import jakarta.inject.Singleton

internal object AllJobHandlersModule : KAbstractModule() {
    override fun configure() {
        install(JobQueueEmptyMapBindingsModule)
    }

    @Provides
    @Singleton
    @ForSqsConsumers
    fun provideAllJobHandlers(
        @ForSqsConsumers handlers: Map<String, JobHandlerProvider<*>>,
    ): AllJobHandlers {
        @Suppress("UNCHECKED_CAST")
        return AllJobHandlers(handlers as Map<String, JobHandlerProvider<MqJob>>)
    }
}
