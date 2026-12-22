package com.faire.catalogs.inventory.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.proto.data.Product

internal object FaireLocationWriteBlockedMetric : LongCounterMetric<FaireLocationWriteBlockedMetric>(
    MetricDefinition(
        name = "faire.catalogs.inventory.faire_location_write.blocked",
        description = "Inventory writes rejected because they targeted a Faire-managed inventory location " +
            "without a Fulfilled by Faire or order management change source.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.INVENTORY,
        labels = listOf(Labels.CREATED_WITH),
    ),
) {
    object Labels : MetricLabels<FaireLocationWriteBlockedMetric>() {
        val CREATED_WITH = enumLabelOptional<Product.CreatedWith>(
            name = "created_with",
            description = "Change source of the rejected write, absent when no change source was set.",
        )
    }
}
