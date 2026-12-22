package com.faire.pdp.producers.suggested_orders.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.pdp.producers.suggested_orders.SuggestedOrderDrift
import com.faire.pdp.producers.suggested_orders.metrics.SuggestedOrderDriftMetric.Labels.DRIFT
import com.faire.pdp.producers.suggested_orders.metrics.SuggestedOrderDriftMetric.Labels.SECTION_TYPE
import com.faire.proto.data.SuggestedOrdersSectionTypeEnum.SuggestedOrdersSectionType

internal object SuggestedOrderDriftMetric : LongCounterMetric<SuggestedOrderDriftMetric>(
    MetricDefinition(
        name = "faire.pdp.suggested_orders.drift",
        description = "Counts suggested order options on the PDP that no longer match the catalog, split by the " +
            "kind of drift and by section type, to size how often each kind happens before deciding how much of " +
            "it to handle rather than suppress.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.PRODUCT_PAGE,
        labels = listOf(DRIFT, SECTION_TYPE),
    ),
) {
    fun record(
        drift: SuggestedOrderDrift,
        sectionType: SuggestedOrdersSectionType,
    ) = increment(DRIFT withValue drift, SECTION_TYPE withValue sectionType)

    object Labels : MetricLabels<SuggestedOrderDriftMetric>() {
        val DRIFT = enumLabel<SuggestedOrderDrift>(
            name = "drift",
            description = "How the previous order diverges from what the catalog offers today",
        )
        val SECTION_TYPE = enumLabel<SuggestedOrdersSectionType>(
            name = "section_type",
            description = "Whether the section is Previously ordered or a variant upsell",
        )
    }
}
