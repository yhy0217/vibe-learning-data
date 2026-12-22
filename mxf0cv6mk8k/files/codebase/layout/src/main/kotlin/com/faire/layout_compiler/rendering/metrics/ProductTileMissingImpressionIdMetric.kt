package com.faire.layout_compiler.rendering.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

/**
 * Counts product tiles dropped from rendering because they have no impression ID. Recorded with the
 * product area of the container the tile belongs to.
 */
internal object ProductTileMissingImpressionIdMetric : LongCounterMetric<ProductTileMissingImpressionIdMetric>(
    MetricDefinition(
        name = "faire.layout.product_tile.missing_impression_id",
        description = "Counts product tiles dropped from rendering because they have no impression ID, by container.",
        unit = MetricUnit.ITEM,
        productArea = ProductArea.PRODUCT_TILE,
        labels = listOf(Labels.CONTAINER_KEY),
    ),
) {
    object Labels : MetricLabels<ProductTileMissingImpressionIdMetric>() {
        val CONTAINER_KEY = stringLabel(
            name = "container_key",
            description = "The container whose tile had no impression ID.",
        )
    }
}
