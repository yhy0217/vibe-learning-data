package com.faire.core.event.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object InMemoryRetrySubmittedCounter : LongCounterMetric<InMemoryRetrySubmittedCounter>(
    MetricDefinition(
        name = "faire.kafka.in_memory_retry.submitted",
        description = "The number of retry tasks successfully submitted to the thread pool.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.EVENTS,
        labels = listOf(
            Labels.STREAM_NAME,
            Labels.CONSUMER_NAME,
        ),
    ),
) {
    object Labels : MetricLabels<InMemoryRetrySubmittedCounter>() {
        val STREAM_NAME = Labels.stringLabel("stream_name")
        val CONSUMER_NAME = Labels.stringLabel("consumer_name")
    }
}
