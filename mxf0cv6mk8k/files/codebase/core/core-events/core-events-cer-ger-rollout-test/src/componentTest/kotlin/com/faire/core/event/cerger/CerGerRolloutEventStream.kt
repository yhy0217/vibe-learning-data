package com.faire.core.event.cerger

import com.faire.common.test.ResettableFake
import com.faire.core.event.AllEventConsumers
import com.faire.core.event.Event
import com.faire.core.event.EventBus
import com.faire.core.event.EventConsumerConfigs
import com.faire.core.event.EventWrapper
import com.faire.core.event.StreamName
import com.faire.core.event.eventWrapperType
import com.google.gson.Gson
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Stands in for the event stream between the publishing service and the consuming service.
 *
 * The usual [com.faire.core.event.TestEventBus] hands the published event object straight to the consumer, which only
 * works while both services are compiled against the same event class. During a rollout they are not, so this bus does
 * what a real stream does: serialize what the publisher wrote, then deserialize it as the event class the registered
 * consumer is compiled against. That is the same encode/decode pair
 * [com.faire.core.event.RealStreamEventDispatcher] applies to a record it reads off the stream.
 */
@Singleton
internal class CerGerRolloutEventStream @Inject internal constructor(
    private val gson: Gson,
    private val allEventConsumers: Provider<AllEventConsumers>,
    private val eventConsumerConfigs: Provider<EventConsumerConfigs>,
) : EventBus, ResettableFake {
    private val written = mutableListOf<String>()

    /** The raw records the publishing service put on the stream, in publish order. */
    val records: List<String>
        get() = written.toList()

    override fun <E : Event> publish(streamName: StreamName, eventWrapper: EventWrapper<E>) {
        publishBatch(streamName, listOf(eventWrapper))
    }

    override fun <E : Event> publishBatch(streamName: StreamName, eventWrappers: List<EventWrapper<E>>) {
        if (eventWrappers.isEmpty()) return

        val records = eventWrappers.map { gson.toJson(it) }
        written += records

        val consumers = allEventConsumers.get()[streamName]
        if (consumers.isEmpty()) return

        val wrapperType = eventConsumerConfigs.get().getEventClass(consumers).kotlin.eventWrapperType()
        val received = records.map { record ->
            val wrapper: EventWrapper<Event> = gson.fromJson(record, wrapperType)
            wrapper.event
        }

        for (consumer in consumers.getSingleEventConsumers()) {
            for (event in received) {
                consumer.consume(event)
            }
        }
        for (consumer in consumers.getBatchEventConsumers()) {
            consumer.consumeBatch(received)
        }
    }

    override fun reset() {
        written.clear()
    }
}
