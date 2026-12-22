package com.faire.core.event.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object InMemoryRetryDeserializationFailuresDroppedCounter :
    LongCounterMetric<InMemoryRetryDeserializationFailuresDroppedCounter>(
        MetricDefinition(
            name = "faire.kafka.in_memory_retry.deserialization_failures_dropped",
            description = "The number of deserialization failures that were dropped by in-memory retry strategy.",
            unit = MetricUnit.UNIT,
            productArea = ProductArea.EVENTS,
            labels = listOf(
                Labels.STREAM_NAME,
            ),
        ),
    ) {
    object Labels : MetricLabels<InMemoryRetryDeserializationFailuresDroppedCounter>() {
        val STREAM_NAME = Labels.stringLabel("stream_name")
    }
}
