package com.faire.core.event

import com.faire.common.test.ResettableFake
import com.faire.core.env.AwsRegion
import com.faire.core.env.ServiceName
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.google.gson.Gson
import com.google.inject.Injector
import com.google.inject.Key
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.annotation.concurrent.GuardedBy

private val logger = Logger.getLogger(ProductArea.EVENTS)
private val EVENTS_TESTED_FOR_DESERIALIZATION = ConcurrentHashMap.newKeySet<Class<out Event>>()
private val FALLBACK_TEST_SERVICE_NAME = ServiceName("test")

/**
 * Implementation of EventBus used for testing.
 */
@Singleton
class TestEventBus @Inject internal constructor(
    private val clock: Clock,
    private val allEventConsumersProvider: Provider<AllEventConsumers>,
    private val injector: Injector,
) : EventBus, AsyncEventBus, ResettableFake {
    private val gson: Gson? by lazy {
        injector.getExistingBinding(Key.get(Gson::class.java))
            ?.provider
            ?.get()
    }
    private val serviceName: ServiceName by lazy {
        injector.getExistingBinding(Key.get(ServiceName::class.java))
            ?.provider
            ?.get()
            ?: FALLBACK_TEST_SERVICE_NAME
    }
    private val awsRegion: AwsRegion? by lazy {
        injector.getExistingBinding(Key.get(AwsRegion::class.java))
            ?.provider
            ?.get()
    }

    private class Stream(
        // While true, newly published events will be stored in unconsumedEvents instead of consumed
        var pauseConsumption: Boolean = false,
        // all published events (including unconsumed)
        val publishedEventWrappers: MutableList<EventWrapper<*>> = mutableListOf(),
        // events that have been published but not consumed
        val unconsumedEventWrappers: MutableList<EventWrapper<*>> = mutableListOf(),
    ) {
        val publishedEvents: List<Event>
            get() = publishedEventWrappers.map { it.event }

        val unconsumedEvents: List<Event>
            get() = unconsumedEventWrappers.map { it.event }
    }

    @GuardedBy("this")
    private val streams = mutableMapOf<Class<out Event>, Stream>()

    private val asyncCalls = AtomicLong(0)

    /** Use to simulate another service publishing an event, for testing local consumers. */
    fun <E : Event> simulatePublish(event: E) {
        val streamName = eventStreamName(event::class.java, serviceName, awsRegion)
        val consumerStreamName = consumerStreamName(event::class.java, streamName)

        val allEventConsumers = allEventConsumersProvider.get()

        if (allEventConsumers[consumerStreamName].isEmpty()) {
            logger.info("No consumer bound for $consumerStreamName")
        }

        val eventWrapper = EventWrapper(
            event,
            published_at = clock.currentDateTime(),
            dispatched_at = clock.currentDateTime(),
            root_operation_id = null,
            root_operation_type = null,
            publisher = "backend",
            publisher_region = null,
        )
        publish(streamName, eventWrapper)
    }

    fun <E : Event> simulatePublishBatch(events: List<E>) {
        if (events.isEmpty()) {
            return
        }

        val allEventConsumers = allEventConsumersProvider.get()

        val eventClass = events.first()::class.java
        val streamName = eventStreamName(eventClass, serviceName, awsRegion)
        val consumers = allEventConsumers[consumerStreamName(eventClass, streamName)]

        if (consumers.isEmpty()) {
            logger.info("No consumer bound for ${consumerStreamName(eventClass, streamName)}")
        }

        val eventWrappers = events.map { event ->
            EventWrapper(
                event,
                published_at = clock.currentDateTime(),
                dispatched_at = clock.currentDateTime(),
                root_operation_id = null,
                root_operation_type = null,
                publisher = "backend",
                publisher_region = null,
            )
        }
        publishBatch(streamName, eventWrappers)
    }

    override fun <E : Event> publish(
        streamName: StreamName,
        eventWrapper: EventWrapper<E>,
    ) {
        publishInternal(streamName, eventWrapper)
    }

    override fun <E : Event> publishBatch(
        streamName: StreamName,
        eventWrappers: List<EventWrapper<E>>,
    ) {
        publishBatchInternal(streamName, eventWrappers)
    }

    override fun <E : Event> publishBatchAsync(
        streamName: StreamName,
        eventWrappers: List<EventWrapper<E>>,
    ) {
        asyncCalls.incrementAndGet()
        publishBatchInternal(streamName, eventWrappers)
    }

    private fun <E : Event> publishInternal(
        streamName: StreamName,
        eventWrapper: EventWrapper<E>,
    ) {
        synchronized(this) {
            val stream = streams.getOrPut(eventWrapper.event::class.java) { Stream() }
            stream.publishedEventWrappers.add(eventWrapper)
            if (stream.pauseConsumption) {
                stream.unconsumedEventWrappers.add(eventWrapper)
                return
            }
        }
        consumeEvents(streamName, listOf(eventWrapper.event))
    }

    private fun <E : Event> publishBatchInternal(
        streamName: StreamName,
        events: List<EventWrapper<E>>,
    ) {
        synchronized(this) {
            val stream = streams.getOrPut(events.first().event::class.java) { Stream() }
            stream.publishedEventWrappers.addAll(events)
            if (stream.pauseConsumption) {
                stream.unconsumedEventWrappers.addAll(events)
                return
            }
        }
        consumeEvents(streamName, events.map { it.event })
    }

    private fun <E : Event> consumeEvents(streamName: StreamName, events: List<E>) {
        val configuredGson = gson
        if (configuredGson != null) {
            for (event in events) {
                if (event is ProtoEvent<*>) {
                    continue
                }
                if (EVENTS_TESTED_FOR_DESERIALIZATION.add(event::class.java)) {
                    try {
                        configuredGson.fromJson(configuredGson.toJson(event), event::class.java)
                    } catch (t: Throwable) {
                        logger.error(t, "Failed to serialize/deserialize ${event::class.simpleName}")
                        throw t
                    }
                }
            }
        }

        if (events.isEmpty()) {
            return
        }

        val allEventConsumers = allEventConsumersProvider.get()

        val consumers = allEventConsumers[consumerStreamName(events.first()::class.java, streamName)]

        for (consumer in consumers.getSingleEventConsumers()) {
            for (event in events) {
                consumer.consume(event)
            }
        }

        for (consumer in consumers.getBatchEventConsumers()) {
            consumer.consumeBatch(events)
        }
    }

    /** Toggle whether to pause consumption of a given event.
     * If unpausing, will consume all remaining unconsumed events*/
    inline fun <reified E : Event> setEventConsumptionPaused(paused: Boolean) {
        setEventConsumptionPaused(E::class.java, paused)
    }

    fun <E : Event> setEventConsumptionPaused(eventClass: Class<E>, paused: Boolean) {
        synchronized(this) {
            val stream = streams.getOrPut(eventClass) { Stream() }
            stream.pauseConsumption = paused
        }
        // flush events when unpausing
        if (!paused) {
            flushUnconsumedEventsInBatch(eventClass)
        }
    }

    /** Consume all published but unconsumed events in a single batch*/
    inline fun <reified E : Event> flushUnconsumedEventsInBatch() = flushUnconsumedEventsInBatch(E::class.java)

    fun <E : Event> flushUnconsumedEventsInBatch(eventClass: Class<E>) {
        val eventsToConsume: List<E>
        synchronized(this) {
            @Suppress("UNCHECKED_CAST")
            eventsToConsume = streams[eventClass]?.unconsumedEvents as? List<E> ?: listOf()
            streams[eventClass]?.unconsumedEventWrappers?.clear()
        }

        consumeEvents(eventStreamName(eventClass, serviceName, awsRegion), eventsToConsume)
    }

    @Synchronized
    fun publishedEvents(): List<Event> = streams.values.flatMap { it.publishedEvents }

    /** Clear all consumed and unconsumed events, return list of published events*/
    inline fun <reified E : Event> takeEvents(): List<E> = takeEvents(E::class.java)

    @Synchronized
    fun <E : Event> takeEvents(eventClass: Class<E>): List<E> {
        return takeEventWrappers(eventClass).map { it.event }
    }

    /** Clear all consumed and unconsumed events, return list of published event wrappers. */
    inline fun <reified E : Event> takeEventWrappers(): List<EventWrapper<E>> = takeEventWrappers(E::class.java)

    @Synchronized
    fun <E : Event> takeEventWrappers(eventClass: Class<E>): List<EventWrapper<E>> {
        @Suppress("UNCHECKED_CAST")
        return streams.remove(eventClass)?.publishedEventWrappers?.toList() as? List<EventWrapper<E>> ?: listOf()
    }

    inline fun <reified E : Event> listPublishedEvents(): List<E> = listPublishedEvents(E::class.java)

    @Synchronized
    fun <E : Event> listPublishedEvents(eventClass: Class<E>): List<E> {
        @Suppress("UNCHECKED_CAST")
        return streams[eventClass]?.publishedEvents as? List<E> ?: listOf()
    }

    inline fun <reified E : Event> clearEvents() {
        takeEvents(E::class.java)
    }

    fun clearAllEvents() {
        streams.clear()
    }

    @Synchronized
    override fun reset() {
        streams.clear()
        asyncCalls.set(0)
    }

    fun getAsyncCalls(): Long {
        return asyncCalls.get()
    }

    private fun consumerStreamName(eventClass: Class<out Event>, publisherStreamName: StreamName): StreamName {
        if (publisherStreamName.streamName.startsWith("proto_")) {
            return publisherStreamName
        }
        return if (ProtoEvent::class.java.isAssignableFrom(eventClass)) {
            StreamName("proto_${publisherStreamName.streamName}")
        } else {
            publisherStreamName
        }
    }
}
