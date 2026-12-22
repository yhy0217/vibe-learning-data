package com.faire.core.event

import com.faire.common.mapToSet
import com.google.inject.TypeLiteral

fun EventStreamConsumerProviders.Companion.of(
    streamName: StreamName,
    eventConsumerConfigs: EventConsumerConfigs,
    vararg eventConsumers: EventConsumer<*>,
): EventStreamConsumerProviders {
    val singleEventConsumers = eventConsumers.filterIsInstance<SingleEventConsumer<*>>()
    val batchEventConsumers = eventConsumers.filterIsInstance<BatchEventConsumer<*>>()
    return of(streamName, eventConsumerConfigs, singleEventConsumers, batchEventConsumers)
}

fun EventStreamConsumerProviders.Companion.of(
    streamName: StreamName,
    eventConsumerConfigs: EventConsumerConfigs,
    singleEventConsumers: Collection<SingleEventConsumer<*>>,
    batchEventConsumers: Collection<BatchEventConsumer<*>>,
): EventStreamConsumerProviders {
    return EventStreamConsumerProviders(
        streamName = streamName,
        singleEventConsumerProviders = singleEventConsumers.asSingleProviders(),
        batchEventConsumerProviders = batchEventConsumers.asBatchProviders(),
        eventConsumerConfigs = eventConsumerConfigs,
    )
}

fun EventStreamConsumerProviders.Companion.of(
    streamName: StreamName,
    eventConsumerConfigs: EventConsumerConfigs,
    singleEventConsumerProviders: Set<EventConsumerProvider<out SingleEventConsumer<out Event>>>,
    batchEventConsumerProviders: Set<EventConsumerProvider<out BatchEventConsumer<out Event>>>,
): EventStreamConsumerProviders {
    val singleProviders = singleEventConsumerProviders as Set<EventConsumerProvider<SingleEventConsumer<Event>>>
    val batchProviders = batchEventConsumerProviders as Set<EventConsumerProvider<BatchEventConsumer<Event>>>
    return EventStreamConsumerProviders(streamName, singleProviders, batchProviders, eventConsumerConfigs)
}

fun <C : SingleEventConsumer<*>> Collection<C>.asSingleProviders():
    Set<EventConsumerProvider<SingleEventConsumer<Event>>> {
    return mapToSet { it.getProvider<SingleEventConsumer<Event>>() }
}

fun <C : BatchEventConsumer<*>> Collection<C>.asBatchProviders():
    Set<EventConsumerProvider<BatchEventConsumer<Event>>> {
    return mapToSet { it.getProvider<BatchEventConsumer<Event>>() }
}

@Suppress("UNCHECKED_CAST")
inline fun <reified C : EventConsumer<Event>> EventConsumer<*>.getProvider(): EventConsumerProvider<C> {
    return EventConsumerProvider(TypeLiteral.get(this::class.java) as TypeLiteral<C>) { this as C }
}
