package com.faire.core.event.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object OtherRegionEventSleepDurationMetric : LongDistributionMetric<OtherRegionEventSleepDurationMetric>(
    MetricDefinition(
        name = "faire.event.consumer.other_region.sleep.duration",
        description = "How much the consumer sleeps when consuming an event from another region",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.EVENTS,
        labels = listOf(
            Labels.STREAM_NAME,
        ),
    ),
) {
    object Labels : MetricLabels<OtherRegionEventSleepDurationMetric>() {
        val STREAM_NAME = Labels.stringLabel(
            name = "streamname",
            description = "The name of the event stream (Kafka topic)",
        )
    }
}
