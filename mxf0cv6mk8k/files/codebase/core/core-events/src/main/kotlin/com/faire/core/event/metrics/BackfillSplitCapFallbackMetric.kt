package com.faire.core.event.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object BackfillSplitCapFallbackMetric : LongCounterMetric<BackfillSplitCapFallbackMetric>(
    MetricDefinition(
        name = "faire.event.consumer.backfill_split.cap_fallback",
        description = """
            Counts chunks where backfill chunk splitting exceeded the max calls-per-chunk cap and fell back to an
            unsplit batch call.
        """.trimIndent(),
        unit = MetricUnit.UNIT,
        productArea = ProductArea.EVENTS,
        labels = listOf(Labels.STREAM_NAME),
    ),
) {
    object Labels : MetricLabels<BackfillSplitCapFallbackMetric>() {
        val STREAM_NAME = stringLabel("stream_name")
    }
}
