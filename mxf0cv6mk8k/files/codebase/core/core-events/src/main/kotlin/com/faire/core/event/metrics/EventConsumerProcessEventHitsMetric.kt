package com.faire.core.event.metrics

import com.faire.core.event.EventMetricLabels.Status
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.observability.metrics.labelsOf
import com.faire.core.proto.observability.CanaryRoleLabel
import com.faire.core.proto.observability.MetricUnit
import com.faire.core.proto.observability.VersionLabel

internal object EventConsumerProcessEventHitsMetric :
    LongCounterMetric<EventConsumerProcessEventHitsMetric>(
        MetricDefinition(
            name = "faire.event.consumer.process_event.hits",
            description = "Tracks the number of events processed",
            unit = MetricUnit.HIT,
            productArea = ProductArea.EVENTS,
            labels = listOf(
                Labels.STATUS,
            ),
            sharedLabels = labelsOf(
                EventConsumerLabelScope.Labels.STREAM_NAME,
                EventConsumerLabelScope.Labels.IS_KAFKA,
                EventConsumerLabelScope.Labels.PUBLISHER,
                EventConsumerLabelScope.Labels.EXTERNAL,
                EventConsumerLabelScope.Labels.PUBLISHER_REGION,
                EventConsumerLabelScope.Labels.PRIORITY,
            ),
            withCanaryRole = CanaryRoleLabel.ENABLED,
            withVersion = VersionLabel.DISABLED,
        ),
    ),
    EventConsumerLabelScope {
    object Labels : MetricLabels<EventConsumerProcessEventHitsMetric>() {
        val STATUS = enumLabel<Status>("status")
    }
}
