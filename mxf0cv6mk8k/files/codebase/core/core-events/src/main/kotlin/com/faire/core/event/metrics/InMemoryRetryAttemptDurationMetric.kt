package com.faire.core.event.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object InMemoryRetryAttemptDurationMetric : LongDistributionMetric<InMemoryRetryAttemptDurationMetric>(
    MetricDefinition(
        name = "faire.kafka.in_memory_retry.attempt_duration",
        description = "The duration of individual retry attempts made by the in-memory retry strategy.",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.EVENTS,
        labels = listOf(
            Labels.STREAM_NAME,
            Labels.CONSUMER_NAME,
        ),
    ),
) {
    object Labels : MetricLabels<InMemoryRetryAttemptDurationMetric>() {
        val STREAM_NAME = Labels.stringLabel("stream_name")
        val CONSUMER_NAME = Labels.stringLabel("consumer_name")
    }
}
