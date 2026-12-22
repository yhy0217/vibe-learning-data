package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

/**
 * Counts, per signal source, the Shopify variants that source was checked against and whether it matched. Each
 * classified variant counts once for every source the brand selected, so a source's match rate is its matched count
 * over its total. A variant matched by several sources counts as matched for each of them. `OTHER` is not counted
 * because the classifier never matches it.
 */
internal object PreorderSignalSourceClassificationMetric : LongCounterMetric<PreorderSignalSourceClassificationMetric>(
    MetricDefinition(
        name = "faire.shopify.preorder_sync.signal_source_classification",
        description = "Shopify variants checked by each selected preorder signal source, by whether the source matched.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.PREORDERS,
        labels = listOf(Labels.SIGNAL_SOURCE, Labels.RESULT),
    ),
) {
    enum class Result {
        MATCHED,
        NOT_MATCHED,
    }

    object Labels : MetricLabels<PreorderSignalSourceClassificationMetric>() {
        val SIGNAL_SOURCE = enumLabel<PreorderSignalSource>("signal_source")
        val RESULT = enumLabel<Result>("result")
    }
}
