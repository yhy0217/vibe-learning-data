package com.faire.products.inventory.metrics

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object FulfilledByFaireMultiLocationOpenOrderMetric :
    LongCounterMetric<FulfilledByFaireMultiLocationOpenOrderMetric>(
        MetricDefinition(
            name = "faire.backend.inventory.fbf_multi_location_migration.open_order",
            description = "Counts open brand orders the Fulfilled by Faire multi-location inventory migration tags with " +
                "an inventory location, by the location's manager.",
            unit = MetricUnit.ITEM,
            productArea = ProductArea.FULFILLED_BY_FAIRE,
            labels = listOf(Labels.LOCATION, Labels.RESULT, Labels.DRY_RUN),
        ),
    ) {
    fun record(location: InventoryLocationManagedBy, result: OpenOrderResult, count: Int, dryRun: Boolean) {
        record(
            count,
            Labels.LOCATION withValue location,
            Labels.RESULT withValue result,
            Labels.DRY_RUN withValue dryRun,
        )
    }

    enum class OpenOrderResult {
        TAGGED,
        FAILED,
    }

    object Labels : MetricLabels<FulfilledByFaireMultiLocationOpenOrderMetric>() {
        val LOCATION = enumLabel<InventoryLocationManagedBy>("location")
        val RESULT = enumLabel<OpenOrderResult>("result")
        val DRY_RUN = booleanLabel("dry_run")
    }
}
