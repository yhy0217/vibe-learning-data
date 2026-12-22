package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object EntityResolutionVariantNotFoundMetric : LongCounterMetric<EntityResolutionVariantNotFoundMetric>(
    MetricDefinition(
        name = "faire.shop_integration.brand.shopify.entity_resolution.variant_not_found",
        description = "Count of entity resolution matches skipped because their Shopify variant could not be found.",
        unit = MetricUnit.OCCURRENCE,
        productArea = ProductArea.BRAND_SHOPIFY_SETUP,
        labels = listOf(Labels.REASON),
    ),
) {
    enum class Reason {
        NOT_ON_POS_LINK,
        NOT_IN_REQUEST,
    }

    object Labels : MetricLabels<EntityResolutionVariantNotFoundMetric>() {
        val REASON = enumLabel<Reason>(
            name = "reason",
            description = "Whether the variant is missing from the brand's Shopify variants or from the request",
        )
    }
}
