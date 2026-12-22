package com.faire.core.event

import com.faire.metrics.ClassNameMetricLabel
import com.faire.metrics.MetricsClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val EVENT_FILTERED_OUT_COUNTER_METRIC_NAME = "faire.event.publisher.events_filtered_out"

@Singleton
internal class EventFilterManager @Inject constructor(
    private val metricsClient: MetricsClient,
    private val eventFilters: Set<EventFilter>,
) {
    /**
     * Checks all registered [EventFilter]s and returns true if the event is not filtered out by any of them.
     */
    fun shouldPublishEvent(event: Event): Boolean {
        for (filter in eventFilters) {
            if (!filter.shouldPublish(event)) {
                instrumentFilteredOutEvent(filter, event)
                return false
            }
        }

        return true
    }

    private fun instrumentFilteredOutEvent(eventFilter: EventFilter, event: Event) {
        incrementFilteredOutEventCounter(eventFilter, event)
    }

    private fun incrementFilteredOutEventCounter(eventFilter: EventFilter, event: Event) {
        metricsClient.incrementCounter(
            identifier = EVENT_FILTERED_OUT_COUNTER_METRIC_NAME,
            labels = listOf(
                ClassNameMetricLabel("event_filter", eventFilter::class),
                ClassNameMetricLabel("event", event::class),
            ),
        )
    }
}
