package com.faire.core.event.metrics

import com.faire.core.event.RealStreamEventDispatcher.DispatchDecision
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.CanaryRoleLabel
import com.faire.core.proto.observability.MetricUnit
import com.faire.core.proto.observability.VersionLabel

internal object EventDispatchDecisionsMetric : LongCounterMetric<EventDispatchDecisionsMetric>(
    MetricDefinition(
        name = "faire.event.dispatcher.decisions",
        description = "For each (event, consumer) pair, the number of events that were dispatched or rejected.",
        unit = MetricUnit.EVENT,
        withCanaryRole = CanaryRoleLabel.DISABLED,
        withVersion = VersionLabel.DISABLED,
        productArea = ProductArea.EVENTS,
        labels = listOf(
            Labels.STREAM_NAME,
            Labels.CONSUMER,
            Labels.DISPATCH_DECISION,
        ),
    ),
) {
    object Labels : MetricLabels<EventDispatchDecisionsMetric>() {
        val STREAM_NAME = stringLabel("stream_name")
        val CONSUMER = classNameLabel("consumer")
        val DISPATCH_DECISION = enumLabel<DispatchDecision>("dispatch_decision")
    }
}
