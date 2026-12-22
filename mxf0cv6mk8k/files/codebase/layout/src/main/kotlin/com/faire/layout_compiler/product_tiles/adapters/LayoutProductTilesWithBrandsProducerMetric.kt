package com.faire.layout_compiler.product_tiles.adapters

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.DoubleDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.layout_compiler.ComponentDisplayPage

internal object LayoutProductTilesWithBrandsProducerMetric :
    DoubleDistributionMetric<LayoutProductTilesWithBrandsProducerMetric>(
        MetricDefinition(
            name = "faire.layout.product_tiles.filtered_out_percentage",
            description = "Percentage of products filtered out",
            unit = MetricUnit.PERCENT,
            productArea = ProductArea.LAYOUT_SERVICE,
            labels = listOf(
                Labels.DISPLAY_PAGE,
            ),
        ),
    ) {
    object Labels : MetricLabels<LayoutProductTilesWithBrandsProducerMetric>() {
        val DISPLAY_PAGE = enumLabel<ComponentDisplayPage>("displayPage")
    }
}
