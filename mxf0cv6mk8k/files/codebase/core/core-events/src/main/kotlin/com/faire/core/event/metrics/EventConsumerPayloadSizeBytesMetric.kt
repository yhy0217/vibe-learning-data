package com.faire.core.event.metrics

import com.faire.core.event.EventEncoding
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.CanaryRoleLabel
import com.faire.core.proto.observability.MetricUnit
import com.faire.core.proto.observability.VersionLabel

internal object EventConsumerPayloadSizeBytesMetric :
    LongDistributionMetric<EventConsumerPayloadSizeBytesMetric>(
        MetricDefinition(
            name = "faire.event.consumer.payload.size_bytes",
            description = "On-the-wire size in bytes of a single consumed event payload (Kafka value bytes as received).",
            unit = MetricUnit.BYTE,
            productArea = ProductArea.EVENTS,
            labels = listOf(Labels.ENCODING, Labels.STREAM_NAME),
            withCanaryRole = CanaryRoleLabel.DISABLED,
            withVersion = VersionLabel.DISABLED,
        ),
    ) {
    object Labels : MetricLabels<EventConsumerPayloadSizeBytesMetric>() {
        val ENCODING = enumLabel<EventEncoding>("encoding")
        val STREAM_NAME = stringLabel("stream_name")
    }
}
