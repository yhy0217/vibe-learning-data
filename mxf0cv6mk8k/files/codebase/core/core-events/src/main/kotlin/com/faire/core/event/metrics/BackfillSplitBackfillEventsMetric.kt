package com.faire.core.event.metrics

import com.faire.core.event.BackfillSplitStrategy
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object BackfillSplitBackfillEventsMetric : LongCounterMetric<BackfillSplitBackfillEventsMetric>(
    MetricDefinition(
        name = "faire.event.consumer.backfill_split.backfill_events",
        description = """
            Shadow count of backfill events a split strategy would give their own batch call or leave in a call
            shared with other traffic. Dispatch is not affected.
        """.trimIndent(),
        unit = MetricUnit.EVENT,
        productArea = ProductArea.EVENTS,
        labels = listOf(
            Labels.STREAM_NAME,
            Labels.STRATEGY,
            Labels.OUTCOME,
        ),
    ),
) {
    enum class Outcome {
        OWN_CALL,
        SHARED_CALL,
    }

    object Labels : MetricLabels<BackfillSplitBackfillEventsMetric>() {
        val STREAM_NAME = stringLabel("stream_name")
        val STRATEGY = enumLabel<BackfillSplitStrategy>("strategy")
        val OUTCOME = enumLabel<Outcome>("outcome")
    }
}
