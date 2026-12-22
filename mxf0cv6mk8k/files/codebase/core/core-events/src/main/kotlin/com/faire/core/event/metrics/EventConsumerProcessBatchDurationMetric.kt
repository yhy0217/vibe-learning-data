package com.faire.core.event.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.labelsOf
import com.faire.core.proto.observability.CanaryRoleLabel
import com.faire.core.proto.observability.MetricUnit
import com.faire.core.proto.observability.VersionLabel

internal object EventConsumerProcessBatchDurationMetric :
    LongDistributionMetric<EventConsumerProcessBatchDurationMetric>(
        MetricDefinition(
            name = "faire.event.consumer.process_batch.duration",
            description = "The duration of processing a batch of events in the event consumer",
            unit = MetricUnit.MILLISECOND,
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
