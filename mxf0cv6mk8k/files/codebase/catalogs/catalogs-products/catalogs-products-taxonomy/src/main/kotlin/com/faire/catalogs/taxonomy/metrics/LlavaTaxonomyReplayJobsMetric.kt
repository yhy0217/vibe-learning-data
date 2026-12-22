package com.faire.catalogs.taxonomy.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object LlavaTaxonomyReplayJobsMetric : LongCounterMetric<LlavaTaxonomyReplayJobsMetric>(
    MetricDefinition(
        name = "faire.taxonomy.llava_replay.jobs",
        description = "Counts product taxonomy prediction jobs published (or that would be, in a dry run) by the " +
            "LLaVA taxonomy replay backfill.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.TAXONOMY,
        labels = listOf(Labels.DRY_RUN),
    ),
) {
    object Labels : MetricLabels<LlavaTaxonomyReplayJobsMetric>() {
        val DRY_RUN = booleanLabel("dry_run")
    }
}
