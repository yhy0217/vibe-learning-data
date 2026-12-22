package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

/**
 * Counts the Shopify variants [ShopifyPreorderClassificationService] classifies, by whether each one is a preorder.
 * Recorded every time a product's variants are classified, so a product classified again counts again.
 */
internal object PreorderVariantClassificationMetric : LongCounterMetric<PreorderVariantClassificationMetric>(
    MetricDefinition(
        name = "faire.shopify.preorder_sync.variant_classification",
        description = "Shopify variants classified for preorder sync, by whether the variant is a preorder.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.PREORDERS,
        labels = listOf(Labels.RESULT),
    ),
) {
    enum class Result {
        PREORDER,
        NOT_PREORDER,
    }

    object Labels : MetricLabels<PreorderVariantClassificationMetric>() {
        val RESULT = enumLabel<Result>("result")
    }
}
