package com.faire.catalogs.products.inventory_signals.metrics

import com.faire.catalogs.persistence.entities.ProductInventoryStatusTransitionReason
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object BrandInventoryAlertDigestRowMetric :
    LongCounterMetric<BrandInventoryAlertDigestRowMetric>(
        MetricDefinition(
            name = "faire.catalogs.inventory_alerts.digest.rows",
            description = "Pending inventory alert transitions resolved by the brand digest, tagged by reason.",
            unit = MetricUnit.UNIT,
            productArea = ProductArea.INVENTORY,
            labels = listOf(Labels.REASON),
        ),
    ) {
    fun recordRows(reason: ProductInventoryStatusTransitionReason, count: Int) {
        record(count, Labels.REASON withValue reason)
    }

    object Labels : MetricLabels<BrandInventoryAlertDigestRowMetric>() {
        val REASON = enumLabel<ProductInventoryStatusTransitionReason>(
            name = "reason",
            description = "Why the transition was resolved.",
        )
    }
}
