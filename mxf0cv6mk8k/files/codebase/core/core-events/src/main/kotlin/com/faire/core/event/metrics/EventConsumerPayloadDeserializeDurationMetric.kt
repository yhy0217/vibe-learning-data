package com.faire.core.event.metrics

import com.faire.core.event.EventEncoding
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.CanaryRoleLabel
import com.faire.core.proto.observability.MetricUnit
import com.faire.core.proto.observability.VersionLabel

internal object EventConsumerPayloadDeserializeDurationMetric :
    LongDistributionMetric<EventConsumerPayloadDeserializeDurationMetric>(
        MetricDefinition(
            name = "faire.event.consumer.payload.deserialize_duration",
            description = "Time to deserialize a single event payload from the transport bytes (JSON or proto).",
            unit = MetricUnit.MILLISECOND,
            productArea = ProductArea.EVENTS,
            labels = listOf(Labels.ENCODING, Labels.STREAM_NAME),
            withCanaryRole = CanaryRoleLabel.DISABLED,
            withVersion = VersionLabel.DISABLED,
        ),
    ) {
    object Labels : MetricLabels<EventConsumerPayloadDeserializeDurationMetric>() {
        val ENCODING = enumLabel<EventEncoding>("encoding")
        val STREAM_NAME = stringLabel("stream_name")
    }
}
