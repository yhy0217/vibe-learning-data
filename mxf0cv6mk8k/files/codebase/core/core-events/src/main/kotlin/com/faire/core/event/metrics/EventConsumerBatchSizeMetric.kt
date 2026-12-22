package com.faire.core.event.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.labelsOf
import com.faire.core.proto.observability.CanaryRoleLabel
import com.faire.core.proto.observability.MetricUnit
import com.faire.core.proto.observability.VersionLabel

internal object EventConsumerBatchSizeMetric :
    LongDistributionMetric<EventConsumerBatchSizeMetric>(
        MetricDefinition(
            name = "faire.event.consumer.batch_size",
            description = "The size of a batch of events to be dispatched",
            unit = MetricUnit.ITEM,
            productArea = ProductArea.EVENTS,
            sharedLabels = labelsOf(
                EventConsumerLabelScope.Labels.STREAM_NAME,
                EventConsumerLabelScope.Labels.IS_KAFKA,
                EventConsumerLabelScope.Labels.PRIORITY,
            ),
            withCanaryRole = CanaryRoleLabel.DISABLED,
            withVersion = VersionLabel.DISABLED,
        ),
    ),
    EventConsumerLabelScope
