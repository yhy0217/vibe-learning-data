package com.faire.layout.brand_page.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

object BrandPageElementGenerationDistributionMetric :
    LongDistributionMetric<BrandPageElementGenerationDistributionMetric>(
        MetricDefinition(
            name = "faire.layout.brand_page.element.generation",
            description = "The time taken to generate a brand page element",
            unit = MetricUnit.MILLISECOND,
            productArea = ProductArea.BRAND_PAGE,
            labels = listOf(Labels.RECOMMENDER_CLASS),
        ),
    ) {
    object Labels : MetricLabels<BrandPageElementGenerationDistributionMetric>() {
        val RECOMMENDER_CLASS = stringLabel(
            name = "recommender_class",
            description = "The class of the recommender that generated the element",
        )
    }
}
