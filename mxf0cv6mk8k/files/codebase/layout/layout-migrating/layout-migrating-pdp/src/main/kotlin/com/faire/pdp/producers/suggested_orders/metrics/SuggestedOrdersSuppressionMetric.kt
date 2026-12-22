package com.faire.pdp.producers.suggested_orders.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersSuppression
import com.faire.pdp.producers.suggested_orders.metrics.SuggestedOrdersSuppressionMetric.Labels.REASON
import com.faire.pdp.producers.suggested_orders.metrics.SuggestedOrdersSuppressionMetric.Labels.SECTION_TYPE
import com.faire.proto.data.SuggestedOrdersSectionTypeEnum.SuggestedOrdersSectionType

internal object SuggestedOrdersSuppressionMetric : LongCounterMetric<SuggestedOrdersSuppressionMetric>(
    MetricDefinition(
        name = "faire.pdp.suggested_orders.suppression",
        description = "Counts suggested order cards dropped and PDP views where the section was withheld, split by " +
            "the rule that dropped or withheld them and by section type, to size what each rule costs.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.PRODUCT_PAGE,
        labels = listOf(REASON, SECTION_TYPE),
    ),
) {
    fun record(
        suppression: SuggestedOrdersSuppression,
        sectionType: SuggestedOrdersSectionType,
    ) = increment(REASON withValue suppression, SECTION_TYPE withValue sectionType)

    object Labels : MetricLabels<SuggestedOrdersSuppressionMetric>() {
        val REASON = enumLabel<SuggestedOrdersSuppression>(
            name = "reason",
            description = "Why a card was dropped or the section was withheld",
        )
        val SECTION_TYPE = enumLabel<SuggestedOrdersSectionType>(
            name = "section_type",
            description = "Whether the section is Previously ordered or a variant upsell",
        )
    }
}
