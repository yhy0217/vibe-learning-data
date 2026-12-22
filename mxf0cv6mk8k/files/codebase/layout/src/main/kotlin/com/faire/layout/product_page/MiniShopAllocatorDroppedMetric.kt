package com.faire.layout.product_page

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object MiniShopAllocatorDroppedMetric : LongCounterMetric<MiniShopAllocatorDroppedMetric>(
    MetricDefinition(
        name = "faire.layout.buy_mode_pdp.allocator.dropped",
        description = "Counts mini-shop carousels excluded to preserve unique visible products and the brand grid.",
        unit = MetricUnit.ITEM,
        productArea = ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS,
        labels = listOf(Labels.SLOT, Labels.REASON),
    ),
) {
    object Labels : MetricLabels<MiniShopAllocatorDroppedMetric>() {
        val SLOT = enumLabel<MiniShopSlot>("slot")
        val REASON = enumLabel<MiniShopDropReason>("reason")
    }
}
