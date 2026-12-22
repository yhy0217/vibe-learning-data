package com.faire.layout.faire_source_checkout_interstitial.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

/**
 * Recorded exactly once per Faire Source checkout interstitial grid resolution. Every non-[Outcome.RESOLVED]
 * outcome sends the retailer straight to checkout with an empty interstitial, so without this counter a
 * search outage is indistinguishable from a retailer with nothing to recommend.
 */
internal object FaireSourceCheckoutInterstitialOutcomeMetric :
    LongCounterMetric<FaireSourceCheckoutInterstitialOutcomeMetric>(
        MetricDefinition(
            name = "faire.layout.faire_source.checkout_interstitial.outcome",
            description = "Whether the Faire Source checkout interstitial resolved a product grid, or why it did not.",
            unit = MetricUnit.REQUEST,
            productArea = ProductArea.FAIRE_SOURCE,
            labels = listOf(Labels.OUTCOME),
        ),
    ) {
    object Labels : MetricLabels<FaireSourceCheckoutInterstitialOutcomeMetric>() {
        val OUTCOME = enumLabel<Outcome>(
            name = "outcome",
            description = "Whether a grid was resolved, or why it was not; exactly one is recorded per resolution.",
        )
    }

    enum class Outcome {
        RESOLVED,

        /** The retailer has no non-checked-out carted products to anchor on. */
        NO_CARTED_PRODUCTS,

        /** The search RPC threw. */
        RETRIEVAL_ERROR,

        /** Search returned no products with a token. */
        EMPTY_RPC_RESPONSE,
    }
}
