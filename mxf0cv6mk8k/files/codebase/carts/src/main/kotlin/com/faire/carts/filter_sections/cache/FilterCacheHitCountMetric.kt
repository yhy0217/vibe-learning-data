package com.faire.carts.filter_sections.cache

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object FilterCacheHitCountMetric : LongCounterMetric<FilterCacheHitCountMetric>(
    MetricDefinition(
        name = "faire.carts.filter_section_cache.count",
        description = "Records cart filter section cache hits",
        unit = MetricUnit.HIT,
        productArea = ProductArea.CART,
        labels = listOf(
            Labels.CACHE_HIT,
        ),
    ),
) {
    object Labels : MetricLabels<FilterCacheHitCountMetric>() {
        val CACHE_HIT = booleanLabel("cache_hit")
    }
}
