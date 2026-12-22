package com.faire.core.event.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object EventProducerDelayFromPublishToJob : LongDistributionMetric<EventProducerDelayFromPublishToJob>(
    MetricDefinition(
        name = "faire.event.producer.delay_from_publish_to_job",
        description = "",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.EVENTS,
        labels = listOf(
            Labels.STREAM_NAME,
        ),
    ),
) {
    object Labels : MetricLabels<EventProducerDelayFromPublishToJob>() {
        val STREAM_NAME = stringLabel("streamname")
    }
}
