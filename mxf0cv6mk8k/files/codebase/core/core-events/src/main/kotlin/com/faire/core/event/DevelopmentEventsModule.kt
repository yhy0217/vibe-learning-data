package com.faire.core.event

import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

class DevelopmentEventsModule : KAbstractModule() {
    override fun configure() {
        install(EventEmptyMapBindingsModule)
        install(EventGsonAdapterWarmupModule)

        bind<EventBus>().to<ImmediateConsumeEventBus>()
    }
}

/** Event bus that immediately routes publishes to consumers to allow testing self consuming events in development. */
@Singleton
internal class ImmediateConsumeEventBus @Inject constructor(
    private val allEventConsumersProvider: Provider<AllEventConsumers>,
) : EventBus {
    override fun <E : Event> publish(
        streamName: StreamName,
        eventWrapper: EventWrapper<E>,
    ) {
        consumeSingle(streamName, eventWrapper)
        consumeBatch(streamName, listOf(eventWrapper))
    }

    override fun <E : Event> publishBatch(
        streamName: StreamName,
        eventWrappers: List<EventWrapper<E>>,
    ) {
        for (eventWrapper in eventWrappers) {
            consumeSingle(streamName, eventWrapper)
        }

        consumeBatch(streamName, eventWrappers)
    }

    private fun <E : Event> consumeSingle(
        streamName: StreamName,
        eventWrapper: EventWrapper<E>,
    ) {
        val consumers = allEventConsumersProvider.get()[streamName]
        for (consumer in consumers.getSingleEventConsumers()) {
            consumer.consume(eventWrapper.event)
        }
    }

    private fun <E : Event> consumeBatch(
        streamName: StreamName,
        eventWrappers: Collection<EventWrapper<E>>,
    ) {
        val consumers = allEventConsumersProvider.get()[streamName]

        val events = eventWrappers.map { it.event }
        for (consumer in consumers.getBatchEventConsumers()) {
            consumer.consumeBatch(events)
        }
    }
}
