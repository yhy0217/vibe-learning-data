package com.faire.homepage.critical_restocks.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.proto.observability.MetricUnit

internal object CriticalRestocksFeedDedupExcludedMetric : LongCounterMetric<CriticalRestocksFeedDedupExcludedMetric>(
    MetricDefinition(
        name = "faire.layout.critical_restocks.feed_dedup.excluded",
        description = "Products removed from the homepage Ideas For You results that were served because they are " +
            "in the Critical Restocks carousel, to size how much of page 1 the dedup takes.",
        unit = MetricUnit.ITEM,
        productArea = ProductArea.LOGGED_IN_HOMEPAGE,
        labels = listOf(),
    ),
)
