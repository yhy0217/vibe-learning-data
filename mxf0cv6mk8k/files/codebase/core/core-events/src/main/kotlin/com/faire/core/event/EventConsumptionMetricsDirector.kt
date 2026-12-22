package com.faire.core.event

import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.ProductAreaTagProvider
import com.faire.core.logging.proto.ProductArea
import com.faire.core.tracing.operation
import com.google.inject.assistedinject.Assisted
import io.opentracing.Span
import io.opentracing.Tracer
import jakarta.inject.Inject

/**
 * Provides necessary metrics for tracking event consumption across services.
 */
internal class EventConsumptionMetricsDirector @Inject constructor(
    consumerConfigs: EventConsumerConfigs,
    private val tracer: Tracer,
    @Assisted private val consumerProviders: EventStreamConsumerProviders,
    @Assisted private val streamId: String,
) {
    private val eventClass = consumerConfigs.getEventClass(consumerProviders)
    private val streamName = consumerProviders.streamName
    private val isExternalEventStream = consumerConfigs.isExternalEventStream(consumerProviders)

    inline fun <T> enterEventProcessSpan(
        wrappers: List<EventWrapper<Event>>,
        publisher: String,
        publisherRegion: String,
        consumerName: String,
        logMetadata: Map<String, String>,
        fn: (Span) -> T,
    ): T {
        val context = mutableMapOf(
            EventMetricLabels.TAG_EXTERNAL to isExternalEventStream.toString(),
            EventMetricLabels.TAG_PUBLISHED_AT to wrappers.minOf { it.published_at },
            // TODO (Adriel-M): Clean up when dispatched_at is not null
            EventMetricLabels.TAG_DISPATCHED_AT to wrappers.asSequence()
                .filter { it.dispatched_at != null }
                .minOfOrNull { it.dispatched_at!! }
                .toString(),
            EventMetricLabels.TAG_EVENT_CLASS_NAME to eventClass.simpleName,
            EventMetricLabels.TAG_STREAM to streamName.streamName,
            EventMetricLabels.TAG_SHARD to streamId,
            EventMetricLabels.TAG_PUBLISHER to publisher,
            EventMetricLabels.TAG_EVENT_CONSUMER to consumerName,
            EventMetricLabels.TAG_PUBLISHER_REGION to publisherRegion,
            EventMetricLabels.TAG_BATCH_SIZE to wrappers.size,
        )

        val singleWrapper = wrappers.singleOrNull()
        // Don't put the event data in the traces if this has multiple events wrappers
        if (singleWrapper != null) {
            context[EventMetricLabels.TAG_EVENT_DATA] = singleWrapper.event.toString()
        }

        val commonRootOperation = CommonRootOperation.of(wrappers)

        return LoggingMdc.operation(
            tracer,
            operation = "event.process",
            resource = streamName.streamName,
            rootOperationId = commonRootOperation?.id,
            rootOperationType = commonRootOperation?.type,
            context = logMetadata + context,
            productArea = ProductAreaTagProvider.of(ProductArea.EVENTS),
            code = fn,
        )
    }

    interface Factory {
        fun create(consumerProviders: EventStreamConsumerProviders, streamId: String): EventConsumptionMetricsDirector
    }
}
