package com.faire.carts.producers

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object CartSummarySideCartDisclaimerDegradedMetric :
    LongCounterMetric<CartSummarySideCartDisclaimerDegradedMetric>(
        MetricDefinition(
            name = "faire.carts.cart_summary.side_cart_disclaimer_degraded",
            description = "Side-cart summaries rendered without a disclaimer because the calculator RPC gave none",
            unit = MetricUnit.UNIT,
            productArea = ProductArea.CART,
            labels = listOf(Labels.REASON),
        ),
    ) {
    enum class Reason {
        MISSING,
        DEGRADED,
    }

    object Labels : MetricLabels<CartSummarySideCartDisclaimerDegradedMetric>() {
        val REASON = enumLabel<Reason>("reason")
    }
}
