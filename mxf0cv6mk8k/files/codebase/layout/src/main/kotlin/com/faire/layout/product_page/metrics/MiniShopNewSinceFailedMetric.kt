package com.faire.layout.product_page.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal enum class MiniShopNewSinceFailure { FILTER_NOT_APPLIED, SEARCH_ERROR }

internal object MiniShopNewSinceFailedMetric : LongCounterMetric<MiniShopNewSinceFailedMetric>(
    MetricDefinition(
        name = "faire.layout.buy_mode_pdp.new_since.failed",
        description = "Counts returning-retailer carousels hidden because search failed or did not apply the recency bound.",
        unit = MetricUnit.ERROR,
        productArea = ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS,
        labels = listOf(Labels.REASON),
    ),
) {
    object Labels : MetricLabels<MiniShopNewSinceFailedMetric>() {
        val REASON = enumLabel<MiniShopNewSinceFailure>("reason")
    }
}
