package com.faire.backfila.client.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object BackfillRunMetric : LongCounterMetric<BackfillRunMetric>(
    MetricDefinition(
        name = "faire.backfill.run",
        description = "The number of records processed by a backfill run",
        unit = MetricUnit.RECORD,
        productArea = ProductArea.BACKFILA,

        labels = listOf(
            Labels.BACKFILL_ID,
            Labels.RESOURCE_NAME,
            Labels.RUN,
        ),
    ),
) {

    enum class Run {
        DRY_RUN,
        WET_RUN,
    }

    object Labels : MetricLabels<BackfillRunMetric>() {
        val BACKFILL_ID = stringLabel("backfill_id")

        val RESOURCE_NAME = stringLabel(
            name = "resource_name",
            description = "The name of the backfill class",
        )

        val RUN = enumLabel<Run>("run")
    }
}
