package com.faire.layout_compiler.brand_tiles.producers

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.DoubleDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.layout_compiler.ComponentDisplayPage

internal object BrandTileProducerMetric :
    DoubleDistributionMetric<BrandTileProducerMetric>(
        MetricDefinition(
            name = "faire.layout.brand_tiles.filtered_out_percentage",
            description = "Percentage of brand tokens filtered out when creating brand tiles",
            unit = MetricUnit.PERCENT,
            productArea = ProductArea.LAYOUT_SERVICE,
            labels = listOf(
                Labels.DISPLAY_PAGE,
            ),
        ),
    ) {
    object Labels : MetricLabels<BrandTileProducerMetric>() {
        val DISPLAY_PAGE = enumLabel<ComponentDisplayPage>("displayPage")
    }
}
