package com.faire.carts.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object BackInStockItemOutcomeMetric : LongCounterMetric<BackInStockItemOutcomeMetric>(
    MetricDefinition(
        name = "faire.carts.back_in_stock_item.outcome",
        description = "Counts each back-in-stock cart item lookup by how it ended, with exactly one outcome per " +
            "request. NO_BRAND_CART_LEFT means every candidate brand cart was dropped before a pick. " +
            "NO_ACTIVE_CART, NO_ITEM and NO_BRAND_CART_LEFT all return the same empty response to the caller.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.PRODUCT_PURCHASABILITY,
        labels = listOf(
            Labels.OUTCOME,
        ),
    ),
) {
    enum class Outcome {
        NO_ACTIVE_CART,
        NO_ITEM,
        NO_BRAND_CART_LEFT,
        ITEM,
    }

    object Labels : MetricLabels<BackInStockItemOutcomeMetric>() {
        val OUTCOME = enumLabel<Outcome>("outcome")
    }

    fun record(outcome: Outcome) {
        increment(Labels.OUTCOME withValue outcome)
    }
}
