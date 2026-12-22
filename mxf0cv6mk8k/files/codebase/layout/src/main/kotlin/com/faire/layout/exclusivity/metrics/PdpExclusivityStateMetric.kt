package com.faire.layout.exclusivity.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState.State

internal object PdpExclusivityStateMetric : LongCounterMetric<PdpExclusivityStateMetric>(
    MetricDefinition(
        name = "faire.layout.pdp.exclusivity.state",
        description = "Counts Layout product detail and promo requests by their exclusivity availability state.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.EXCLUSIVITY,
        labels = listOf(Labels.ENDPOINT, Labels.STATE),
    ),
) {
    enum class Endpoint {
        PRODUCT_DETAIL_PAGE,
        PRODUCT_PROMO_MESSAGES,
    }

    object Labels : MetricLabels<PdpExclusivityStateMetric>() {
        val ENDPOINT = enumLabel<Endpoint>("endpoint")
        val STATE = stringLabel("state", "A lowercase exclusivity availability enum name, skipped, or none.")
    }

    fun recordState(endpoint: Endpoint, state: State?) = recordStateTag(endpoint, state?.name?.lowercase() ?: "none")

    fun recordSkipped(endpoint: Endpoint) = recordStateTag(endpoint, "skipped")

    private fun recordStateTag(endpoint: Endpoint, state: String) {
        increment(Labels.ENDPOINT withValue endpoint, Labels.STATE withValue state)
    }
}
