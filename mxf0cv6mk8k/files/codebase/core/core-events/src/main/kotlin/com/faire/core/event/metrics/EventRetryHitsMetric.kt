package com.faire.core.event.metrics

import com.faire.core.event.EventMetricLabels.Status
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object EventRetryHitsMetric : LongCounterMetric<EventRetryHitsMetric>(
    MetricDefinition(
        name = "faire.event.consumer.retry_event.hits",
        description = "Tracks the number of event retries",
        unit = MetricUnit.HIT,
        productArea = ProductArea.EVENTS,
        labels = listOf(
            Labels.STREAM_NAME,
            Labels.PUBLISHER,
            Labels.EXTERNAL,
            Labels.STATUS,
        ),
    ),
) {
    object Labels : MetricLabels<EventRetryHitsMetric>() {
        val STATUS = enumLabel<Status>("status")
        val STREAM_NAME = stringLabel("streamname", "The name of the stream")
        val PUBLISHER = stringLabelOptional("publisher", "Event publisher")
        val EXTERNAL = booleanLabel("external", "Is external event stream")
    }
}
