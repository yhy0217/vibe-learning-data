package com.faire.vendor.easypost.shipment_tracking.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

object EasyPostInferredProviderFuzzyMatchMetric : LongCounterMetric<EasyPostInferredProviderFuzzyMatchMetric>(
    MetricDefinition(
        name = "faire.easypost.shipment_tracking.inferred_provider_fuzzy_match",
        description = "Counts whether an EasyPost-inferred carrier fuzzy-matches the brand-provided " +
            "shipping provider name when deciding whether to update the shipment provider.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.SHIPPING,
        labels = listOf(
            Labels.MATCH_RESULT,
        ),
    ),
) {
    object Labels : MetricLabels<EasyPostInferredProviderFuzzyMatchMetric>() {
        val MATCH_RESULT = Labels.enumLabel<InferredProviderFuzzyMatchResult>(
            name = "match_result",
            description = "Whether the inferred carrier fuzzy-matched the brand-provided provider name",
        )
    }
}

enum class InferredProviderFuzzyMatchResult {
    MATCH,
    NO_MATCH,
}
