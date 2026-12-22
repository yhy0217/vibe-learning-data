package com.faire.layout.exclusivity.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object BrandPageExclusivityHiddenMetric : LongCounterMetric<BrandPageExclusivityHiddenMetric>(
    MetricDefinition(
        name = "faire.layout.brand_page.exclusivity.hidden",
        description = "Counts brand page views where Layout hid the exclusivity card and header tag because the " +
            "viewer's state needs replicated data that is missing, by what was missing.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.EXCLUSIVITY,
        labels = listOf(Labels.REASON),
    ),
) {
    enum class Reason {
        MISSING_REQUEST,
        MISSING_AGREEMENT,
        MISSING_COMMITMENT_SPEND,
    }

    object Labels : MetricLabels<BrandPageExclusivityHiddenMetric>() {
        val REASON = enumLabel<Reason>("reason")
    }
}
