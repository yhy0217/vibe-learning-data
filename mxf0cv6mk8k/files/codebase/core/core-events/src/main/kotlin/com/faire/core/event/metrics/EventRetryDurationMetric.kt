package com.faire.core.event.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.labelsOf
import com.faire.core.proto.observability.MetricUnit

internal object EventRetryDurationMetric :
    LongDistributionMetric<EventRetryDurationMetric>(
        MetricDefinition(
            name = "faire.event.consumer.retry_event.duration",
            description = "Tracks the duration of retrying an event",
            unit = MetricUnit.MILLISECOND,
            productArea = ProductArea.EVENTS,
            sharedLabels = labelsOf(
                EventConsumerLabelScope.Labels.STREAM_NAME,
                EventConsumerLabelScope.Labels.PUBLISHER,
                EventConsumerLabelScope.Labels.EXTERNAL,
            ),
        ),
    ),
    EventConsumerLabelScope
