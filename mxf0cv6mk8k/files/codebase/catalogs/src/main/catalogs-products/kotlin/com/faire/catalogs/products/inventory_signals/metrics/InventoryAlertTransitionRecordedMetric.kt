package com.faire.catalogs.products.inventory_signals.metrics

import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object InventoryAlertTransitionRecordedMetric :
    LongCounterMetric<InventoryAlertTransitionRecordedMetric>(
        MetricDefinition(
            name = "faire.catalogs.inventory_alerts.transition.recorded",
            description = "Product inventory status transitions recorded for brand inventory alerts, " +
                "tagged by the status the product moved into.",
            unit = MetricUnit.UNIT,
            productArea = ProductArea.INVENTORY,
            labels = listOf(Labels.TO_STATUS),
        ),
    ) {
    fun record(toStatus: ProductInventoryStatus) {
        increment(Labels.TO_STATUS withValue toStatus)
    }

    object Labels : MetricLabels<InventoryAlertTransitionRecordedMetric>() {
        val TO_STATUS = enumLabel<ProductInventoryStatus>(
            name = "to_status",
            description = "The product inventory status the product moved into.",
        )
    }
}
