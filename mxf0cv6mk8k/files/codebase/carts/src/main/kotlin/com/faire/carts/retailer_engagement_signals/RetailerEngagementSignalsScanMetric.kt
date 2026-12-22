package com.faire.carts.retailer_engagement_signals

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object RetailerEngagementSignalsScanMetric :
    LongCounterMetric<RetailerEngagementSignalsScanMetric>(
        MetricDefinition(
            name = "faire.retailer_engagement_signals.dynamo_candidates.scan",
            description = "Counts retailer_engagement_signals Dynamo scan outcomes: accepted rows, rows " +
                "dropped for an unrecognized action_type or missing/invalid fields, and empty scans.",
            unit = MetricUnit.ITEM,
            productArea = ProductArea.RETAILER_MARKETING,
            labels = listOf(Labels.RESULT),
        ),
    ) {
    enum class Result {
        ACCEPTED,
        DROPPED,
        EMPTY_SCAN,
    }

    object Labels : MetricLabels<RetailerEngagementSignalsScanMetric>() {
        val RESULT = enumLabel<Result>("result")
    }
}
