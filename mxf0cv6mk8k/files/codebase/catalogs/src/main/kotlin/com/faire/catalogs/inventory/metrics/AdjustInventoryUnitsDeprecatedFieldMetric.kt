package com.faire.catalogs.inventory.metrics

import com.faire.catalogs.proto.inventory.AdjustInventoryUnitsRequest
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.proto.data.Product

internal object AdjustInventoryUnitsDeprecatedFieldMetric : LongCounterMetric<AdjustInventoryUnitsDeprecatedFieldMetric>(
    MetricDefinition(
        name = "faire.catalogs.inventory.adjust_inventory_units.deprecated_field",
        description = "AdjustInventoryUnits requests that still set a field due for removal: an option-level " +
            "onHand or committed adjustment, or the request-level inventory location.",
        unit = MetricUnit.REQUEST,
        productArea = ProductArea.INVENTORY,
        labels = listOf(Labels.FIELD, Labels.CREATED_WITH),
    ),
) {
    fun record(request: AdjustInventoryUnitsRequest, createdWith: Product.CreatedWith?) {
        if (request.adjustments.values.any { it.onHand != null || it.committed != null }) {
            increment(Labels.FIELD withValue Field.OPTION_LEVEL_ADJUSTMENT, Labels.CREATED_WITH withValue createdWith)
        }
        if (request.inventoryLocationToken != null) {
            increment(Labels.FIELD withValue Field.REQUEST_LOCATION, Labels.CREATED_WITH withValue createdWith)
        }
    }

    enum class Field {
        OPTION_LEVEL_ADJUSTMENT,
        REQUEST_LOCATION,
    }

    object Labels : MetricLabels<AdjustInventoryUnitsDeprecatedFieldMetric>() {
        val FIELD = enumLabel<Field>("field")
        val CREATED_WITH = enumLabelOptional<Product.CreatedWith>(
            name = "created_with",
            description = "Change source of the request, absent when no change source was set.",
        )
    }
}
