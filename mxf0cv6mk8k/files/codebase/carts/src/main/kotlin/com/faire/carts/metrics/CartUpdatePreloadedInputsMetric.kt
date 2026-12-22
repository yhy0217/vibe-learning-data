package com.faire.carts.metrics

import com.faire.carts.producers.CartUpdatePreloadedInputs
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object CartUpdatePreloadedInputsMetric : LongCounterMetric<CartUpdatePreloadedInputsMetric>(
    MetricDefinition(
        name = "faire.carts.cart_update.preloaded_inputs",
        description = "Counts cart update write transaction attempts given inputs preloaded before the " +
            "transaction, by whether the attempt reused them or resolved them again because the cart changed after " +
            "they were preloaded, and which input changed. A retried transaction is counted once per attempt.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.CART,
        labels = listOf(
            Labels.RESULT,
            Labels.CHANGED_INPUT,
        ),
    ),
) {
    enum class Result {
        REUSED,
        RELOADED,
    }

    object Labels : MetricLabels<CartUpdatePreloadedInputsMetric>() {
        val RESULT = enumLabel<Result>(
            name = "result",
            description = "RELOADED means the write loaded and checked its inputs again inside the transaction.",
        )
        val CHANGED_INPUT = enumLabelOptional<CartUpdatePreloadedInputs.Input>(
            name = "changed_input",
            description = "Set only on RELOADED: the first input, checked in the order context, cart items, " +
                "brand carts, requested ship dates, that no longer matched the preloaded one.",
        )
    }

    fun record(changedInput: CartUpdatePreloadedInputs.Input?) {
        increment(
            Labels.RESULT withValue if (changedInput == null) Result.REUSED else Result.RELOADED,
            Labels.CHANGED_INPUT withValue changedInput,
        )
    }
}
