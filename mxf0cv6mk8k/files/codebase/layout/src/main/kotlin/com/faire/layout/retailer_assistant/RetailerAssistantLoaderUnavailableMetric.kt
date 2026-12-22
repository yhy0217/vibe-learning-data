package com.faire.layout.retailer_assistant

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object RetailerAssistantLoaderUnavailableMetric :
    LongCounterMetric<RetailerAssistantLoaderUnavailableMetric>(
        MetricDefinition(
            name = "faire.layout.retailer_assistant.products_and_brands.loader_unavailable",
            description = """
                Retailer assistant products-and-brands requests where a time-bounded loader timed out or
                failed, leaving its fields unset, by loader and reason.
            """.trimIndent(),
            unit = MetricUnit.REQUEST,
            productArea = ProductArea.AI_TOOLS,
            labels = listOf(Labels.LOADER, Labels.REASON),
        ),
    ) {
    enum class Loader {
        INSIDER_BENEFITS,
        INSIDER_FREE_SHIPPING_REASONS,
        FREE_SHIPPING_RETAILER_CONTEXT,
        BRAND_PROMO_COLLECTIONS,
        FAIRE_FUNDED_PROMOS,
        GUARANTEED_FREE_SHIPPING_THRESHOLDS,
        FREE_SHIPPING_OFFERS,
        PRODUCT_BADGES,
        PRODUCT_BI_SIGNALS,
    }

    enum class Reason {
        TIMEOUT,
        FAILURE,
    }

    object Labels : MetricLabels<RetailerAssistantLoaderUnavailableMetric>() {
        val LOADER = enumLabel<Loader>(
            name = "loader",
            description = "The time-bounded loader whose result was unavailable.",
        )
        val REASON = enumLabel<Reason>(
            name = "reason",
            description = "Whether the loader timed out or failed.",
        )
    }
}
