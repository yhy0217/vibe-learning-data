package com.faire.carts.producers

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object BrandCartDetailsDarkReadComparisonMetric : LongCounterMetric<BrandCartDetailsDarkReadComparisonMetric>(
    MetricDefinition(
        name = "faire.carts.brand_cart_details_dark_read_comparison",
        description = "Records brand cart details dark read comparison results per field",
        unit = MetricUnit.READ,
        productArea = ProductArea.CART,
        labels = listOf(Labels.FIELD, Labels.RESULT, Labels.SOURCE),
    ),
) {
    object Labels : MetricLabels<BrandCartDetailsDarkReadComparisonMetric>() {
        val FIELD = stringLabel(name = "field", description = "The field being compared")
        val RESULT = stringLabel(name = "result", description = "Comparison result: correct, incorrect, or missing")
        val SOURCE = stringLabel(name = "source", description = "The source of the comparison: cart-list or refresh")
    }

    object ResultValues {
        const val CORRECT = "correct"
        const val INCORRECT = "incorrect"
        const val MISSING = "missing"
    }

    object SourceValues {
        const val CART_LIST = "cart-list"
        const val REFRESH = "refresh"
    }
}
