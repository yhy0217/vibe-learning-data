package com.faire.layout.cart.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

/**
 * Recorded exactly once per request on which the recommender ran. Experiment exposure is gated on the
 * would-show decision, so without this counter the non-[Outcome.SHOWN] slice is unmeasurable.
 */
internal object CompleteYourCartOutcomeMetric : LongCounterMetric<CompleteYourCartOutcomeMetric>(
    MetricDefinition(
        name = "faire.layout.cart.complete_your_cart.outcome",
        description = "Whether the Complete-Your-Cart carousel would show on the cart details page. " +
            "SHOWN means the would-show decision passed, which both experiment arms record — in control " +
            "the carousel is not rendered.",
        unit = MetricUnit.REQUEST,
        productArea = ProductArea.CART_RECOMMENDATIONS,
        labels = listOf(Labels.OUTCOME),
    ),
) {
    object Labels : MetricLabels<CompleteYourCartOutcomeMetric>() {
        val OUTCOME = enumLabel<Outcome>(
            name = "outcome",
            description = "Whether the carousel would show, or why it would not; " +
                "exactly one is recorded per request.",
        )
    }

    enum class Outcome {
        /** The would-show decision passed. Recorded by both experiment arms; control renders no carousel. */
        SHOWN,
        EMPTY_CART_READ,
        EMPTY_RPC_RESPONSE,

        /** The cart read or the search RPC threw. */
        RETRIEVAL_ERROR,

        /** The reorder exclusion left fewer than FULL_CART_RECOMMENDATIONS_MIN_PRODUCTS candidates. */
        REORDER_FILTER_BELOW_MIN,
        TILE_RESOLUTION_FAILED,
        BELOW_MIN_TILES,
    }
}
