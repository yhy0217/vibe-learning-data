package com.faire.products.inventory.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object FulfilledByFaireMultiLocationBrandMetric :
    LongCounterMetric<FulfilledByFaireMultiLocationBrandMetric>(
        MetricDefinition(
            name = "faire.backend.inventory.fbf_multi_location_migration.brand",
            description = "Counts per-brand outcomes of the Fulfilled by Faire multi-location inventory migration job.",
            unit = MetricUnit.ITEM,
            productArea = ProductArea.FULFILLED_BY_FAIRE,
            labels = listOf(Labels.RESULT, Labels.DRY_RUN),
        ),
    ) {
    fun increment(result: BrandResult, dryRun: Boolean) {
        increment(
            Labels.RESULT withValue result,
            Labels.DRY_RUN withValue dryRun,
        )
    }

    enum class BrandResult {
        FINISHED,
        FAILED,
        LOCK_HELD,
        SKIPPED_MULTI_LOCATION_DISABLED,
        SKIPPED_MISSING_LOCATION,
        WAITING_FOR_FAIRE_LOCATION,
    }

    object Labels : MetricLabels<FulfilledByFaireMultiLocationBrandMetric>() {
        val RESULT = enumLabel<BrandResult>("result")
        val DRY_RUN = booleanLabel("dry_run")
    }
}
