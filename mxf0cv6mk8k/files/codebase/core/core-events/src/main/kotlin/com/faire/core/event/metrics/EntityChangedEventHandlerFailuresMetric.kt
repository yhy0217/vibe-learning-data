package com.faire.core.event.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object EntityChangedEventHandlerFailuresMetric : LongCounterMetric<EntityChangedEventHandlerFailuresMetric>(
    MetricDefinition(
        name = "faire.event.producer.entity_changed_event_handler_failures",
        description = "Count of EntityChangedEventJob failures per entity table, outcome, and reason.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.EVENTS,
        labels = listOf(
            Labels.ENTITY_TABLE,
            Labels.OUTCOME,
            Labels.REASON,
        ),
    ),
) {
    object Labels : MetricLabels<EntityChangedEventHandlerFailuresMetric>() {
        val ENTITY_TABLE = stringLabel("entity_table")
        val OUTCOME = enumLabel<Outcome>("outcome")
        val REASON = enumLabel<Reason>("reason")
    }

    enum class Outcome {
        RETRY,
        DLQ,
    }

    enum class Reason {
        ENTITIES_NOT_FOUND,
        VERSION_IN_DB_LESS_THAN_IN_JOB,
        UNKNOWN_ERROR,
    }
}
