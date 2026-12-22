package com.faire.core.event.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object InMemoryRetryAttemptCounter : LongCounterMetric<InMemoryRetryAttemptCounter>(
    MetricDefinition(
        name = "faire.kafka.in_memory_retry.attempt",
        description = "The number of individual retry attempts made by the in-memory retry strategy.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.EVENTS,
        labels = listOf(
            Labels.STREAM_NAME,
            Labels.CONSUMER_NAME,
            Labels.SUCCESS,
        ),
    ),
) {
    object Labels : MetricLabels<InMemoryRetryAttemptCounter>() {
        val STREAM_NAME = Labels.stringLabel("stream_name")
        val CONSUMER_NAME = Labels.stringLabel("consumer_name")
        val SUCCESS = Labels.booleanLabel("success")
    }
}
