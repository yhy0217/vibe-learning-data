package com.faire.carts.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object CartUpdateResponseShadowComparisonMetric :
    LongCounterMetric<CartUpdateResponseShadowComparisonMetric>(
        MetricDefinition(
            name = "faire.carts.cart_update.response_shadow_comparison",
            description = "Counts sampled retailer cart updates whose response was built a second time with " +
                "CartUpdateResponseGraph, by whether it matched the cart fetch the update returned.",
            unit = MetricUnit.UNIT,
            productArea = ProductArea.CART,
            labels = listOf(
                Labels.RESULT,
            ),
        ),
    ) {
    enum class Result {
        MATCH,
        MISMATCH,
        COLLABORATORS_ONLY,
    }

    object Labels : MetricLabels<CartUpdateResponseShadowComparisonMetric>() {
        val RESULT = enumLabel<Result>(
            name = "result",
            description = "COLLABORATORS_ONLY means the only differences are brand cart collaborators the shadow " +
                "saw being added later by the asynchronous collaborator insert. Response graph failures are counted in " +
                "faire.producer_runtime.migration.shadow_failure.",
        )
    }

    fun record(result: Result) {
        increment(Labels.RESULT withValue result)
    }
}
