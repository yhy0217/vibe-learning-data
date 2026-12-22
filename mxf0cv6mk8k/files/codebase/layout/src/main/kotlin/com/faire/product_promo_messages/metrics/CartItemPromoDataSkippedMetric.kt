package com.faire.product_promo_messages.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.proto.observability.MetricUnit

internal object CartItemPromoDataSkippedMetric : LongCounterMetric<CartItemPromoDataSkippedMetric>(
    MetricDefinition(
        name = "faire.layout.product_promo_messages.cart_item_skipped",
        description = """
            Counts replicated cart_items rows skipped during /product-promo-messages brand promo
            calculation because projected price or quantity columns were null.
        """.trimIndent(),
        unit = MetricUnit.ITEM,
        productArea = ProductArea.BRAND_PROMOS,
        labels = listOf(),
    ),
)
