package com.faire.carts.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object ProductLeadTimeCartLoadMetric : LongCounterMetric<ProductLeadTimeCartLoadMetric>(
    MetricDefinition(
        name = "faire.carts.custom_lead_time.cart_load",
        description = "Counts cart loads split by whether any product lead-time override was present.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.CUSTOMIZABLE_PRODUCTS,
        labels = listOf(
            Labels.HAS_ANY_PRODUCT_LEVEL_LEAD_TIME,
        ),
    ),
) {
    object Labels : MetricLabels<ProductLeadTimeCartLoadMetric>() {
        val HAS_ANY_PRODUCT_LEVEL_LEAD_TIME = booleanLabel(
            name = "has_any_product_level_lead_time",
            description = "Whether any product in the cart carried a product-level lead-time override.",
        )
    }
}
