package com.faire.layout_compiler.layout_enrichment

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object GetBrandExclusionsExecutionDurationMetric :
    LongDistributionMetric<GetBrandExclusionsExecutionDurationMetric>(
        MetricDefinition(
            name = "faire.layout_compiler.brand_exclusion.execution_duration",
            description = "get brand exclusions execution duration metric.",
            unit = MetricUnit.MILLISECOND,
            productArea = ProductArea.RETAILER_LAYOUT_ELEMENTS,
            labels = listOf(
                Labels.IS_BRAND_INCREMENTALITY_EXCLUSION_RULE_ENABLED,
            ),
        ),
    ) {
    object Labels : MetricLabels<GetBrandExclusionsExecutionDurationMetric>() {
        val IS_BRAND_INCREMENTALITY_EXCLUSION_RULE_ENABLED = booleanLabel(
            name = "Is Brand Incrementality Exclusion Rule Enabled",
            description = "Whether the brand incrementality exclusion rule is enabled.",
        )
    }
}
