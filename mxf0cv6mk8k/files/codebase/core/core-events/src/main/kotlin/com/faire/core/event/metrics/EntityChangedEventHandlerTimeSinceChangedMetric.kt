package com.faire.core.event.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object EntityChangedEventHandlerTimeSinceChangedMetric :
    LongDistributionMetric<EntityChangedEventHandlerTimeSinceChangedMetric>(
        MetricDefinition(
            name = "faire.event.producer.entity_changed_event_handler_time_since_changed",
            description = "Time in milliseconds from entity change to terminal state (success or DLQ) per entity table.",
            unit = MetricUnit.MILLISECOND,
            productArea = ProductArea.EVENTS,
            labels = listOf(
                Labels.ENTITY_TABLE,
                Labels.SUCCESS,
            ),
        ),
    ) {
    object Labels : MetricLabels<EntityChangedEventHandlerTimeSinceChangedMetric>() {
        val ENTITY_TABLE = stringLabel("entity_table")
        val SUCCESS = booleanLabel("success")
    }
}
