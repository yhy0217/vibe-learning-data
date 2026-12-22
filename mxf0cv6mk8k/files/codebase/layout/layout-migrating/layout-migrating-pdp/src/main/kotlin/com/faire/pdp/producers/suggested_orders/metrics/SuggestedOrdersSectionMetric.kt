package com.faire.pdp.producers.suggested_orders.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.pdp.producers.suggested_orders.metrics.SuggestedOrdersSectionMetric.Labels.SECTION_TYPE
import com.faire.proto.data.SuggestedOrdersSectionTypeEnum.SuggestedOrdersSectionType

internal object SuggestedOrdersSectionMetric : LongCounterMetric<SuggestedOrdersSectionMetric>(
    MetricDefinition(
        name = "faire.pdp.suggested_orders.section",
        description = "Counts PDP views that returned a suggested orders section, split by section type, to watch " +
            "how often each shows during rollouts.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.PRODUCT_PAGE,
        labels = listOf(SECTION_TYPE),
    ),
) {
    fun record(sectionType: SuggestedOrdersSectionType) = increment(SECTION_TYPE withValue sectionType)

    object Labels : MetricLabels<SuggestedOrdersSectionMetric>() {
        val SECTION_TYPE = enumLabel<SuggestedOrdersSectionType>(
            name = "section_type",
            description = "Whether the section is Previously ordered or a variant upsell",
        )
    }
}
