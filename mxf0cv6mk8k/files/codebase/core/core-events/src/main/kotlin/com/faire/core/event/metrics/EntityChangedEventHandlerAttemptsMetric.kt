package com.faire.core.event.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object EntityChangedEventHandlerAttemptsMetric : LongCounterMetric<EntityChangedEventHandlerAttemptsMetric>(
    MetricDefinition(
        name = "faire.event.producer.entity_changed_event_handler_attempts",
        description = "Count of EntityChangedEventJob terminal states (success or DLQ) per entity table and attempt number.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.EVENTS,
        labels = listOf(
            Labels.ENTITY_TABLE,
            Labels.SUCCESS,
            Labels.ATTEMPTS,
        ),
    ),
) {
    object Labels : MetricLabels<EntityChangedEventHandlerAttemptsMetric>() {
        val ENTITY_TABLE = stringLabel("entity_table")
        val SUCCESS = booleanLabel("success")
        val ATTEMPTS = byteLabel("attempts")
    }
}
