package com.faire.carts.cart_markdown

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object CartMarkdownSignalsScanMetric :
    LongCounterMetric<CartMarkdownSignalsScanMetric>(
        MetricDefinition(
            name = "faire.cart_markdown_signals.dynamo_signals.scan",
            description = "Counts cart_markdown_signals Dynamo scan outcomes: accepted rows and empty scans.",
            unit = MetricUnit.ITEM,
            productArea = ProductArea.RETAILER_MARKETING,
            labels = listOf(Labels.RESULT),
        ),
    ) {
    enum class Result {
        ACCEPTED,
        EMPTY_SCAN,
    }

    object Labels : MetricLabels<CartMarkdownSignalsScanMetric>() {
        val RESULT = enumLabel<Result>("result")
    }
}
