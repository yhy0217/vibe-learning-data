package com.faire.core.event

import com.faire.core.logging.Logger
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.patchLoggingContext
import com.faire.core.logging.proto.ProductArea
import com.faire.core.logging.setProductArea
import com.faire.core.observability.invariant.Invariant
import com.faire.core.time.Clock
import com.faire.core.tracing.setError
import com.faire.core.tracing.trace
import com.faire.deadline.DeadlineProvider
import com.google.inject.assistedinject.Assisted
import io.opentracing.Tracer
import jakarta.inject.Inject
import java.time.Duration
import java.util.IdentityHashMap

private val logger = Logger.getLogger(ProductArea.EVENTS)

private val BATCH_EVENT_CONSUMER_DEADLINE = Duration.ofSeconds(300)

private const val COLLAPSE_NOT_SUBSET_INVARIANT_KEY = "collapsing_batch_event_consumer.not_subset"

/**
 * Provides the actions to consume a batch of events for a given consumer. This class handles calling expected methods
 * in the right order.
 */
internal class BatchEventStreamConsumerDirector @Inject constructor(
    private val tracer: Tracer,
    private val deadlineProvider: DeadlineProvider,
    private val clock: Clock,
    private val allEventConsumers: AllEventConsumers,
    invariantFactory: Invariant.Factory,
    @Assisted private val multiRegionEventConsumerHelper: MultiRegionEventConsumerHelper,
    @Assisted private val eventConsumptionMetricsDirector: EventConsumptionMetricsDirector,
    @Assisted private val retryHandler: EventRetryStrategy,
) {
    private val invariant = invariantFactory.create(logger)

    fun consumeBatch(
        consumerProvider: EventConsumerProvider<BatchEventConsumer<Event>>,
        publisher: String,
        publisherRegion: String,
        wrappers: List<EventWrapper<Event>>,
        logMetadata: Map<String, String>,
    ): Boolean {
        if (wrappers.isEmpty()) return true

        // TODO (Adriel-M): Clean this up once dispatchedAt is made not null
        val latestDispatchableEventWrapper = wrappers.asSequence()
            .filter { it.dispatched_at != null }
            .maxByOrNull { it.dispatched_at!! }

        if (latestDispatchableEventWrapper != null) {
            multiRegionEventConsumerHelper.maybeSleepWhenConsumingOtherRegionEvent(latestDispatchableEventWrapper)
        }

        val consumer = consumerProvider.get()
        val consumerName = consumer.javaClass.name
        val productArea = allEventConsumers.getProductAreaForConsumer(consumer::class)
        var wrappersToRetry = wrappers

        return eventConsumptionMetricsDirector.enterEventProcessSpan(
            wrappers = wrappers,
            publisher = publisher,
            publisherRegion = publisherRegion,
            consumerName = consumerName,
            logMetadata = logMetadata,
        ) { span ->
            try {
                tracer.trace(EventMetricLabels.OPERATION_CONSUME, consumerName) { innerSpan ->
                    innerSpan.setProductArea(productArea)
                    innerSpan.setTag(EventMetricLabels.TAG_BATCH_SIZE, wrappers.size)
                    LoggingMdc.patchLoggingContext(productArea)
                    deadlineProvider.set(clock.currentInstant().plus(BATCH_EVENT_CONSUMER_DEADLINE))
                    val events = wrappers.map { it.event }
                    if (consumer is CollapsingBatchEventConsumer<Event>) {
                        val collapsed = consumer.collapse(events)
                        wrappersToRetry = resolveCollapsedWrappers(
                            wrappers = wrappers,
                            collapsed = collapsed,
                            consumerName = consumerName,
                        )
                        consumer.consumeCollapsed(collapsed)
                    } else {
                        consumer.consumeBatch(events)
                    }

                    true
                }
            } catch (e: InterruptedException) {
                logger.warn(
                    throwable = e,
                    message = "Consumer got interrupted, will retry ${wrappers.size} events next time",
                    metadata = logMetadata + mapOf(EventMetricLabels.TAG_EVENT_CONSUMER to consumerName),
                )
                throw e // rethrowing so the batch is not confirmed and get retried by Kafka
            } catch (e: Throwable) {
                logger.warn(
                    throwable = e,
                    message = "Consumer failed to consume batch, will retry ${wrappersToRetry.size} of ${wrappers.size} events in job",
                    metadata = logMetadata + mapOf(
                        EventMetricLabels.TAG_EVENT_CONSUMER to consumerName,
                        EventMetricLabels.TAG_RETRY_COUNT to wrappersToRetry.size,
                        EventMetricLabels.TAG_BATCH_SIZE to wrappers.size,
                    ),
                )

                for (wrapper in wrappersToRetry) {
                    retryHandler.retryForConsumptionFailure(
                        eventWrapper = wrapper,
                        consumerName = consumerName,
                    )
                }

                span.setError(e)

                false
            } finally {
                deadlineProvider.remove()
            }
        }
    }

    private fun resolveCollapsedWrappers(
        wrappers: List<EventWrapper<Event>>,
        collapsed: List<Event>,
        consumerName: String,
    ): List<EventWrapper<Event>> {
        val wrapperByEvent = IdentityHashMap<Event, EventWrapper<Event>>(wrappers.size)
        for (wrapper in wrappers) {
            wrapperByEvent[wrapper.event] = wrapper
        }

        val collapsedWrappers = ArrayList<EventWrapper<Event>>(collapsed.size)
        for (event in collapsed) {
            val wrapper = wrapperByEvent.remove(event)
            if (wrapper == null) {
                val message = "CollapsingBatchEventConsumer $consumerName returned an event from collapse() " +
                    "that was not in the input batch"
                invariant.recordInvariantViolationWithKey(
                    key = COLLAPSE_NOT_SUBSET_INVARIANT_KEY,
                    message = message,
                    logMetadata = mapOf(EventMetricLabels.TAG_EVENT_CONSUMER to consumerName),
                )
                error(message)
            }
            collapsedWrappers.add(wrapper)
        }
        return collapsedWrappers
    }

    internal interface Factory {
        fun create(
            consumerProviders: EventStreamConsumerProviders,
            multiRegionEventConsumerHelper: MultiRegionEventConsumerHelper,
            eventConsumptionMetricsDirector: EventConsumptionMetricsDirector,
            retryHandler: EventRetryStrategy,
        ): BatchEventStreamConsumerDirector
    }
}
