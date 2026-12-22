package com.faire.layout.product_page

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object BuyModeJourneyUnknownMetric : LongCounterMetric<BuyModeJourneyUnknownMetric>(
    MetricDefinition(
        name = "faire.layout.buy_mode_pdp.journey.unknown",
        description = "Counts brand journey resolution failures that use control behavior.",
        unit = MetricUnit.ERROR,
        productArea = ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS,
        labels = listOf(Labels.REASON),
    ),
) {
    object Labels : MetricLabels<BuyModeJourneyUnknownMetric>() {
        val REASON = enumLabel<BuyModeJourneyUnknownReason>("reason")
    }
}
