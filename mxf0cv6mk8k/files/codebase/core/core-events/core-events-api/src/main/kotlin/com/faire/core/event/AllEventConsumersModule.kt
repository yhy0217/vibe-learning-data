package com.faire.core.event

import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides
import jakarta.inject.Singleton

internal object AllEventConsumersModule : KAbstractModule() {
    @Provides
    @Singleton
    internal fun providesAllEventConsumers(
        @ForEventDispatchers
        singleEventConsumers: MutableMap<StreamName, Set<EventConsumerProvider<SingleEventConsumer<*>>>>,
        @ForEventDispatchers
        batchEventConsumers: MutableMap<StreamName, Set<EventConsumerProvider<BatchEventConsumer<*>>>>,
        eventConsumerConfigs: EventConsumerConfigs,
    ): AllEventConsumers {
        return AllEventConsumers(
            all = (singleEventConsumers.keys + batchEventConsumers.keys).associateWith { streamName ->
                val singleProviders = singleEventConsumers[streamName].orEmpty()
                val batchProviders = batchEventConsumers[streamName].orEmpty()

                @Suppress("UNCHECKED_CAST")
                EventStreamConsumerProviders(
                    streamName = streamName,
                    singleEventConsumerProviders = singleProviders as Set<EventConsumerProvider<SingleEventConsumer<Event>>>,
                    batchEventConsumerProviders = batchProviders as Set<EventConsumerProvider<BatchEventConsumer<Event>>>,
                    eventConsumerConfigs = eventConsumerConfigs,
                )
            },
            eventConsumerConfigs = eventConsumerConfigs,
        )
    }
}
