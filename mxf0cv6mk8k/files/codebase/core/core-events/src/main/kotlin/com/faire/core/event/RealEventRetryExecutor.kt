package com.faire.core.event

import com.faire.core.event.metrics.EventConsumerLabelScope
import com.faire.core.event.metrics.EventRetryDurationMetric
import com.faire.core.event.metrics.EventRetryHitsMetric
import com.faire.core.logging.Logger
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.ProductAreaTagProvider
import com.faire.core.logging.patchLoggingContext
import com.faire.core.logging.proto.ProductArea
import com.faire.core.logging.setProductArea
import com.faire.core.tracing.operation
import com.faire.core.tracing.setError
import com.faire.core.tracing.trace
import io.opentracing.Tracer
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val OPERATION_NAME = "event.retry"

private val logger = Logger.getLogger(ProductArea.EVENTS)

/**
 * Executes retry operations for event consumers.
 * Encapsulates logic for consumer resolution, execution, and observability.
 */
@Singleton
class RealEventRetryExecutor @Inject internal constructor(
    private val allEventConsumers: AllEventConsumers,
    private val consumerConfigs: EventConsumerConfigs,
    private val tracer: Tracer,
) : EventRetryExecutor {

    /**
     * Resolves and filters consumers for a given stream and optional consumer name.
     */
    override fun resolveConsumers(
        streamName: StreamName,
        consumerName: String?,
    ): List<EventRetryExecutor.ConsumerAdapter> {
        val consumerProviders = allEventConsumers[streamName]
        if (consumerProviders.isEmpty()) {
            logger.warn("Could not find registered consumer for stream $streamName with name: $consumerName")
            return listOf()
        }

        if (consumerName == null) {
            return consumerProviders.map { it.getConsumerAdapter() }
        }

        val resolvedProviders = EventConsumerNameResolver.resolve(
            providers = consumerProviders.singleEventConsumerProviders.toList() +
                consumerProviders.batchEventConsumerProviders.toList(),
            consumerName = consumerName,
        )
        if (resolvedProviders.isEmpty()) {
            logger.error(
                "Couldn't find the consumer with name $consumerName for stream $streamName, " +
                    "retrying all consumers for stream $streamName",
            )
            return consumerProviders.map { it.getConsumerAdapter() }
        }
        return resolvedProviders.map { it.getConsumerAdapter() }
    }

    /**
     * Executes consumers for an event with proper observability and error handling.
     * Returns true if all consumers succeeded, false otherwise.
     */
    override fun <E : Event> executeConsumers(
        consumers: List<EventRetryExecutor.ConsumerAdapter>,
        eventWrapper: EventWrapper<E>,
        streamName: StreamName,
        consumerName: String?,
    ): Boolean {
        val consumerProviders = allEventConsumers[streamName]
        val isExternalEventStream = consumerConfigs.isExternalEventStream(consumerProviders)
        return LoggingMdc.operation(
            tracer,
            operation = OPERATION_NAME,
            resource = streamName.streamName,
            rootOperationId = eventWrapper.root_operation_id,
            rootOperationType = eventWrapper.root_operation_type,
            context = mapOf(
                EventMetricLabels.TAG_EXTERNAL to isExternalEventStream.toString(),
                EventMetricLabels.TAG_PUBLISHED_AT to eventWrapper.published_at,
                EventMetricLabels.TAG_EVENT_CLASS_NAME to eventWrapper.event.javaClass.simpleName,
                EventMetricLabels.TAG_STREAM to streamName.streamName,
                EventMetricLabels.TAG_EVENT_DATA to eventWrapper.event.toString(),
                EventMetricLabels.TAG_PUBLISHER to eventWrapper.publisher.orEmpty(),
                EventMetricLabels.TAG_EVENT_CONSUMER to consumerName.toString(),
            ),
            productArea = ProductAreaTagProvider.of(ProductArea.EVENTS),
        ) {
            EventRetryDurationMetric.trackExecutionTime(
                labels = listOf(
                    EventConsumerLabelScope.Labels.STREAM_NAME withValue streamName.streamName,
                    EventConsumerLabelScope.Labels.PUBLISHER withValue eventWrapper.publisher,
                    EventConsumerLabelScope.Labels.EXTERNAL withValue isExternalEventStream,
                ),
            ) {
                var success = true
                for (consumer in consumers) {
                    tracer.trace(EventMetricLabels.OPERATION_CONSUME, consumer.resource) { span ->
                        val area = consumer.area
                        span.setProductArea(area)
                        LoggingMdc.patchLoggingContext(area)

                        try {
                            consumer.consume(eventWrapper.event)
                        } catch (th: Throwable) {
                            logger.error(th, "Consumer failed to consume retried event: ${eventWrapper.event}")
                            span.setError(th)
                            success = false
                        }
                    }

                    if (!success) break
                }

                EventRetryHitsMetric.increment(
                    EventRetryHitsMetric.Labels.STREAM_NAME withValue streamName.streamName,
                    EventRetryHitsMetric.Labels.PUBLISHER withValue eventWrapper.publisher,
                    EventRetryHitsMetric.Labels.EXTERNAL withValue isExternalEventStream,
                    EventRetryHitsMetric.Labels.STATUS withValue (
                        if (success) EventMetricLabels.Status.Success else EventMetricLabels.Status.Failed
                        ),
                )

                success
            }
        }
    }

    private fun EventConsumerProvider<*>.getConsumerAdapter(): EventRetryExecutor.ConsumerAdapter {
        val consumer: EventConsumer<Event> = get()
        return EventRetryExecutor.ConsumerAdapter(
            resource = consumer.javaClass.name,
            area = allEventConsumers.getProductAreaForConsumer(consumer::class),
            consume = when (consumer) {
                is SingleEventConsumer<Event> -> { event: Event -> consumer.consume(event) }
                is BatchEventConsumer<Event> -> { event: Event -> consumer.consumeBatch(listOf(event)) }
                is ReplicatedEntityEventConsumerContracts<*, *> -> error(
                    "${consumer::class} should either implement SingleEventConsumer or BatchEventConsumer",
                )
            },
        )
    }
}
