package com.faire.products.inventory.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object FulfilledByFaireMultiLocationProductMetric :
    LongCounterMetric<FulfilledByFaireMultiLocationProductMetric>(
        MetricDefinition(
            name = "faire.backend.inventory.fbf_multi_location_migration.product",
            description = "Counts per-product outcomes of the Fulfilled by Faire multi-location inventory migration.",
            unit = MetricUnit.ITEM,
            productArea = ProductArea.FULFILLED_BY_FAIRE,
            labels = listOf(Labels.RESULT, Labels.DRY_RUN),
        ),
    ) {
    fun increment(result: ProductResult, dryRun: Boolean) {
        increment(
            Labels.RESULT withValue result,
            Labels.DRY_RUN withValue dryRun,
        )
    }

    enum class ProductResult {
        UPDATED,
        UNCHANGED,
        FAILED,
    }

    object Labels : MetricLabels<FulfilledByFaireMultiLocationProductMetric>() {
        val RESULT = enumLabel<ProductResult>("result")
        val DRY_RUN = booleanLabel("dry_run")
    }
}
