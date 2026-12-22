package com.faire.core.event.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object OtherRegionEventSleepCountMetric : LongCounterMetric<OtherRegionEventSleepCountMetric>(
    MetricDefinition(
        name = "faire.event.consumer.other_region.sleep.count",
        description = "A counter to count how many times a consumer sleeps when consuming an other region event",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.EVENTS,
        labels = listOf(
            Labels.STREAM_NAME,
        ),
    ),
) {
    object Labels : MetricLabels<OtherRegionEventSleepCountMetric>() {
        val STREAM_NAME = stringLabel(
            name = "streamname",
            description = "The name of the event stream (Kafka topic)",
        )
    }
}
