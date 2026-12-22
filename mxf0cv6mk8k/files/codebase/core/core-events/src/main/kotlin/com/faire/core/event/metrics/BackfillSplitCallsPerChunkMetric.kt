package com.faire.core.event.metrics

import com.faire.core.event.BackfillSplitStrategy
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object BackfillSplitCallsPerChunkMetric : LongDistributionMetric<BackfillSplitCallsPerChunkMetric>(
    MetricDefinition(
        name = "faire.event.consumer.backfill_split.calls_per_chunk",
        description = """
            Shadow number of batch calls a split strategy would make for one publisher's events in a chunk that
            carries backfill events. Dispatch is not affected.
        """.trimIndent(),
        unit = MetricUnit.ITEM,
        productArea = ProductArea.EVENTS,
        labels = listOf(
            Labels.STREAM_NAME,
            Labels.STRATEGY,
        ),
    ),
) {
    object Labels : MetricLabels<BackfillSplitCallsPerChunkMetric>() {
        val STREAM_NAME = stringLabel("stream_name")
        val STRATEGY = enumLabel<BackfillSplitStrategy>("strategy")
    }
}
