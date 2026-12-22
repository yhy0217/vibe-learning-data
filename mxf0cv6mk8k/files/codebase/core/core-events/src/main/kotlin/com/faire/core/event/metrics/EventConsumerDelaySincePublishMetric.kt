package com.faire.core.event.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.labelsOf
import com.faire.core.proto.observability.CanaryRoleLabel
import com.faire.core.proto.observability.MetricResolution
import com.faire.core.proto.observability.MetricUnit
import com.faire.core.proto.observability.VersionLabel

internal object EventConsumerDelaySincePublishMetric :
    LongDistributionMetric<EventConsumerDelaySincePublishMetric>(
        MetricDefinition(
            name = "faire.event.consumer.delay_since_publish",
            description = "Event consumer delay since publish time",
            unit = MetricUnit.MILLISECOND,
            productArea = ProductArea.EVENTS,
            sharedLabels = labelsOf(
                EventConsumerLabelScope.Labels.STREAM_NAME,
                EventConsumerLabelScope.Labels.IS_KAFKA,
                EventConsumerLabelScope.Labels.PUBLISHER,
                EventConsumerLabelScope.Labels.EXTERNAL,
                EventConsumerLabelScope.Labels.PRIORITY,
            ),
            withCanaryRole = CanaryRoleLabel.DISABLED,
            withVersion = VersionLabel.DISABLED,
            withResolution = MetricResolution.HIGH,
        ),
    ),
    EventConsumerLabelScope
