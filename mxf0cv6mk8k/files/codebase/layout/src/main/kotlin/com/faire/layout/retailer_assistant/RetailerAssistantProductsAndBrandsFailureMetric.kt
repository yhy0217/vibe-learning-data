package com.faire.layout.retailer_assistant

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object RetailerAssistantProductsAndBrandsFailureMetric :
    LongCounterMetric<RetailerAssistantProductsAndBrandsFailureMetric>(
        MetricDefinition(
            name = "faire.layout.retailer_assistant.products_and_brands.failure",
            description = """
                Retailer assistant products-and-brands batch-fetch requests that failed,
                by failing node and reason.
            """.trimIndent(),
            unit = MetricUnit.ERROR,
            productArea = ProductArea.AI_TOOLS,
            labels = listOf(Labels.FAILING_NODE, Labels.REASON),
        ),
    ) {
    enum class Reason {
        RETAILER_NOT_FOUND,
        TIMEOUT,
        FAILURE,
    }

    object Labels : MetricLabels<RetailerAssistantProductsAndBrandsFailureMetric>() {
        val FAILING_NODE = stringLabel(
            name = "failing_node",
            description = "The producer node or pre-graph check that failed the request.",
        )
        val REASON = enumLabel<Reason>(
            name = "reason",
            description = "Whether the request failed due to a missing retailer session, timeout, or error.",
        )
    }
}
