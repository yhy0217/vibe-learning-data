package com.faire.catalogs.products.backfill

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object SeasonalMistagCorrectionRowsMetric : LongCounterMetric<SeasonalMistagCorrectionRowsMetric>(
    MetricDefinition(
        name = "faire.returns.seasonal_mistag_correction_rows",
        description = "Counts rows processed by SeasonalMistagCorrectionS3Backfill by outcome.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.RETURNS,
        labels = listOf(Labels.OUTCOME, Labels.DRY_RUN),
    ),
) {
    fun record(outcome: Outcome, dryRun: Boolean) {
        increment(
            Labels.OUTCOME withValue outcome,
            Labels.DRY_RUN withValue dryRun,
        )
    }

    enum class Outcome {
        WOULD_APPLY,
        APPLIED,
        MISSING,
        ALREADY_OVERRIDDEN,
        NO_LONGER_SEASONAL,
        INVALID,
    }

    object Labels : MetricLabels<SeasonalMistagCorrectionRowsMetric>() {
        val OUTCOME = enumLabel<Outcome>("outcome")
        val DRY_RUN = booleanLabel("dry_run")
    }
}
