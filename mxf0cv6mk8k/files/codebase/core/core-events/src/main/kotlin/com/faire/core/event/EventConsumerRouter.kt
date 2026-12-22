package com.faire.core.event

import com.faire.api.ApiException
import com.faire.core.env.Env
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.ProductAreaTagProvider
import com.faire.core.logging.proto.ProductArea
import com.faire.core.tracing.operation
import com.google.gson.Gson
import io.opentracing.Tracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type

@Singleton
class EventConsumerRouter @Inject internal constructor(
    private val consumerConfigs: EventConsumerConfigs,
    private val eventConsumers: AllEventConsumers,
    private val gson: Gson,
    private val env: Env,
    private val tracer: Tracer,
) {
    /**
     * Delivers [request] to every consumer on the stream except those named in
     * [PostEventsRequest.excludedConsumerNames]. The response confirms when a non-empty exclusion list was applied.
     */
    fun sendToConsumers(request: PostEventsRequest): PostEventsResponse {
        val streamName = request.eventStreamName ?: throw ApiException.badRequest("eventStreamName is required")
        sendToConsumers(
            streamName = StreamName(streamName),
            eventJsonBlobs = request.events,
            excludedConsumerNames = request.excludedConsumerNames.toSet(),
        )
        return PostEventsResponse(
            excludedConsumerNamesApplied = if (request.excludedConsumerNames.isEmpty()) null else true,
        )
    }

    /**
     * @param excludedConsumerNames consumers that don't receive these events. Each name is the simple class name, fully
     *   qualified class name, or full type name with type arguments of a consumer bound on [streamName]. Throws a bad
     *   request if a name matches no consumer or more than one, or if the names exclude every consumer on the stream.
     */
    fun sendToConsumers(
        streamName: StreamName,
        eventJsonBlobs: List<String>,
        excludedConsumerNames: Set<String> = setOf(),
    ) {
        val eventConsumersForStream = eventConsumers[streamName]
        val selectedConsumers = selectConsumers(eventConsumersForStream, excludedConsumerNames)
        if (eventConsumersForStream.isEmpty()) {
            if (env.isDevOrSandbox) {
                // In sandboxes we post every event to each service, so this is not an error.
                return
            }

            error("No consumer bound for stream ${streamName.streamName}")
        }

        val eventClass = consumerConfigs.getEventClass(eventConsumersForStream)

        /** A type like EventWrapper<MyEvent> for deserializing */
        val eventWrapperType = object : ParameterizedType {
            override fun getRawType(): Type = EventWrapper::class.java
            override fun getOwnerType(): Type? = null
            override fun getActualTypeArguments(): Array<Type> = arrayOf(eventClass)
        }

        val wrappers = eventJsonBlobs.map { eventJsonBlob ->
            gson.fromJson<EventWrapper<Event>?>(eventJsonBlob, eventWrapperType)
        }
        val events = wrappers.mapNotNull { it?.event }

        // Worker containers don't restore the caller's root operation from request headers, so take it from the
        // wrappers to attribute consumer work to the workload that published the events.
        val commonRootOperation = CommonRootOperation.of(wrappers.filterNotNull())
        LoggingMdc.operation(
            tracer,
            operation = "event.process",
            resource = streamName.streamName,
            rootOperationId = commonRootOperation?.id ?: LoggingMdc.rootOperationId(),
            rootOperationType = if (commonRootOperation != null) {
                commonRootOperation.type
            } else {
                LoggingMdc.rootOperationType()
            },
            isRootOperation = false,
            productArea = ProductAreaTagProvider.of(ProductArea.EVENTS),
        ) {
            for (consumer in eventConsumersForStream.singleEventConsumerProviders.getSelected(selectedConsumers)) {
                for (event in events) {
                    consumer.consume(event)
                }
            }

            for (consumer in eventConsumersForStream.batchEventConsumerProviders.getSelected(selectedConsumers)) {
                consumer.consumeBatch(events)
            }
        }

        val malformedEventCount = eventJsonBlobs.size - events.size
        if (malformedEventCount > 0) {
            error(
                "$malformedEventCount out of ${eventJsonBlobs.size} events deserialized to null for stream " +
                    streamName.streamName,
            )
        }
    }

    /**
     * Matches on [EventConsumerProvider.consumerTypeLiteral], the type the consumer was bound with, rather than the
     * runtime class of the instance, which may be a proxy. One generic class can be bound several times with different
     * type arguments, so only the full type name is guaranteed to identify a single consumer.
     */
    private fun selectConsumers(
        consumers: EventStreamConsumerProviders,
        excludedConsumerNames: Set<String>,
    ): Set<EventConsumerProvider<*>> {
        if (excludedConsumerNames.isEmpty()) return consumers

        val streamName = consumers.streamName.streamName
        val excludedConsumers = excludedConsumerNames.mapTo(mutableSetOf()) { name ->
            val matches = consumers.filter { it.matchesName(name) }
            when (matches.size) {
                0 -> throw ApiException.badRequest(
                    "No consumer named $name on stream $streamName. Consumers: ${consumers.toConsumerTypeNames()}",
                )
                1 -> matches.single()
                else -> throw ApiException.badRequest(
                    "Consumer name $name matches ${matches.toConsumerTypeNames()}, use one of these names",
                )
            }
        }

        val selectedConsumers = consumers - excludedConsumers
        if (selectedConsumers.isEmpty()) {
            throw ApiException.badRequest("Excluded consumers $excludedConsumerNames are every consumer on $streamName")
        }
        return selectedConsumers
    }
}

private fun <C : EventConsumer<Event>> Set<EventConsumerProvider<C>>.getSelected(
    selectedConsumers: Set<EventConsumerProvider<*>>,
): List<C> = asSequence().filter { it in selectedConsumers }.map { it.get() }.toList()

private fun EventConsumerProvider<*>.matchesName(name: String): Boolean =
    name == consumerType.simpleName || name == consumerType.name || name == consumerTypeLiteral.toString()

private fun Collection<EventConsumerProvider<*>>.toConsumerTypeNames(): String =
    joinToString { it.consumerTypeLiteral.toString() }
