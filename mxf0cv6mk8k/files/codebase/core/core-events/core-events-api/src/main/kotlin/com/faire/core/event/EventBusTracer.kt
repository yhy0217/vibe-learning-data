package com.faire.core.event

import com.faire.core.event.ContextFields.COUNT
import com.faire.core.event.ContextFields.IS_BATCH_PUBLISH
import com.faire.core.event.ContextFields.STREAM_NAME
import com.faire.core.event.ContextFields.TRANSPORT
import com.faire.core.tracing.trace
import io.opentracing.Span
import io.opentracing.Tracer
import jakarta.inject.Inject

/**
 * Tracer intended to be used with EventBus implementations, providing standard
 * trace context variables and metadata extraction.
 */
class EventBusTracer(
    private val tracer: Tracer,
    private val transport: String,
    private val traceOperationName: String,
    private val traceContextPrefix: String,
) : Tracer by tracer {
    /**
     * Assisted-injection-like factory for EventBusTracer.
     */
    class Factory @Inject internal constructor(private val tracer: Tracer) {
        fun create(
            transport: String,
            traceOperationName: String = "publish",
            traceContextPrefix: String = "publish.",
        ): EventBusTracer =
            EventBusTracer(tracer, transport, traceOperationName, traceContextPrefix)
    }

    private fun <E : Event, R> trace(
        streamName: StreamName,
        eventWrappers: Collection<EventWrapper<E>>,
        isBatchPublish: Boolean,
        extraContext: Map<String, Any> = mapOf(),
        code: (span: Span) -> R,
    ): R = tracer.trace(
        operation = traceOperationName,
        resource = makeResourceName(eventWrappers),
        context = extraContext.prefixed() +
            mapOf<String, Any>(
                COUNT to eventWrappers.size,
                STREAM_NAME to streamName.streamName,
                TRANSPORT to transport,
                IS_BATCH_PUBLISH to isBatchPublish,
            ).prefixed(),
        code = code,
    )

    fun <E : Event, R> tracePublish(
        streamName: StreamName,
        eventWrapper: EventWrapper<E>,
        extraContext: Map<String, Any> = mapOf(),
        code: (span: Span) -> R,
    ): R = trace(
        streamName = streamName,
        eventWrappers = listOf(eventWrapper),
        isBatchPublish = false,
        extraContext = extraContext,
        code = code,
    )

    fun <E : Event, R> tracePublishBatch(
        streamName: StreamName,
        eventWrappers: Collection<EventWrapper<E>>,
        extraContext: Map<String, Any> = mapOf(),
        code: (span: Span) -> R,
    ): R = trace(
        streamName = streamName,
        eventWrappers = eventWrappers,
        isBatchPublish = true,
        extraContext = extraContext,
        code = code,
    )

    private fun <E : Event> makeResourceName(eventWrappers: Collection<EventWrapper<E>>): String =
        when (val distinctEventTypes = eventWrappers.distinctBy { it.event::class }.count()) {
            1 -> eventWrappers.first().event::class.qualifiedName ?: "<unknown event type>"
            // This is not supposed to happen
            0 -> "<no events>"
            // Neither is this
            else -> "<$distinctEventTypes distinct event types>"
        }

    private fun <T> Map<String, T>.prefixed(): Map<String, T> = mapKeys { (k, _) -> traceContextPrefix + k }
}

private object ContextFields {
    const val COUNT = "count"
    const val STREAM_NAME = "stream_name"
    const val TRANSPORT = "transport"
    const val IS_BATCH_PUBLISH = "is_batch_publish"
}
