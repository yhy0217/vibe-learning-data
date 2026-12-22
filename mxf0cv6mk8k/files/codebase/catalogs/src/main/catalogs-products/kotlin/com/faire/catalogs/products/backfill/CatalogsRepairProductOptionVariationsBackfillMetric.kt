package com.faire.catalogs.products.backfill

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object CatalogsRepairProductOptionVariationsBackfillMetric :
    LongCounterMetric<CatalogsRepairProductOptionVariationsBackfillMetric>(
        MetricDefinition(
            name = "faire.catalogs.repair_option_variations_from_variation_map",
            description = "Counts products processed by CatalogsRepairProductOptionVariationsBackfill.",
            unit = MetricUnit.UNIT,
            productArea = ProductArea.PRODUCTS_API,
            labels = listOf(Labels.RESULT, Labels.DRY_RUN),
        ),
    ) {
    fun record(result: Result, dryRun: Boolean) {
        increment(
            Labels.RESULT withValue result,
            Labels.DRY_RUN withValue dryRun,
        )
    }

    enum class Result {
        REPAIRED,
        SKIPPED_NO_STALE,
        SKIPPED_NOT_FULLY_RESOLVED,
        SKIPPED_COLLISION,
    }

    object Labels : MetricLabels<CatalogsRepairProductOptionVariationsBackfillMetric>() {
        val RESULT = enumLabel<Result>("result")
        val DRY_RUN = booleanLabel("dry_run")
    }
}

internal object CatalogsRepairProductOptionVariationsBackfillOptionMetric :
    LongCounterMetric<CatalogsRepairProductOptionVariationsBackfillOptionMetric>(
        MetricDefinition(
            name = "faire.catalogs.repair_option_variations_from_variation_map.option",
            description = "Counts options processed by CatalogsRepairProductOptionVariationsBackfill.",
            unit = MetricUnit.UNIT,
            productArea = ProductArea.PRODUCTS_API,
            labels = listOf(Labels.RESULT, Labels.DRY_RUN, Labels.OPTION_DELETED),
        ),
    ) {
    fun record(result: Result, dryRun: Boolean, optionDeleted: Boolean) {
        increment(
            Labels.RESULT withValue result,
            Labels.DRY_RUN withValue dryRun,
            Labels.OPTION_DELETED withValue optionDeleted,
        )
    }

    enum class Result {
        REPAIRED,
        SKIPPED_DELETED_NOT_RESOLVED,
        SKIPPED_DELETED_TUPLE_OCCUPIED,
        SKIPPED_DELETED_COLLISION,
        SKIPPED_UNCHANGED,
    }

    object Labels : MetricLabels<CatalogsRepairProductOptionVariationsBackfillOptionMetric>() {
        val RESULT = enumLabel<Result>("result")
        val DRY_RUN = booleanLabel("dry_run")
        val OPTION_DELETED = booleanLabel("option_deleted")
    }
}
