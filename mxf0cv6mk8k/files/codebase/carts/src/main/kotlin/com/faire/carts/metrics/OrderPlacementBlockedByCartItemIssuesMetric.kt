package com.faire.carts.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object OrderPlacementBlockedByCartItemIssuesMetric :
    LongCounterMetric<OrderPlacementBlockedByCartItemIssuesMetric>(
        MetricDefinition(
            name = "faire.carts.order_placement.blocked_by_cart_item_issues",
            description = "Counts order placements rejected with CART_CONTAINS_STALE_ITEMS because recalculating " +
                "cart item issues at order validation found unresolved issues. Brand invoice and purchase order " +
                "carts skip this check.",
            unit = MetricUnit.UNIT,
            productArea = ProductArea.CART,
            labels = listOf(
                Labels.SKIP_REFETCH_AUTO_RESOLUTION_BUCKET,
                Labels.PRODUCER_GRAPH_BUCKET,
                Labels.SKIP_FETCH_AUTO_RESOLUTION_BUCKET,
            ),
        ),
    ) {
    enum class ExperimentBucket {
        TREATMENT,
        CONTROL,
        NOT_IN_EXPERIMENT,
    }

    object Labels : MetricLabels<OrderPlacementBlockedByCartItemIssuesMetric>() {
        val SKIP_REFETCH_AUTO_RESOLUTION_BUCKET = enumLabel<ExperimentBucket>(
            name = "skip_refetch_auto_resolution_bucket",
            description = "The retailer's SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123 bucket, read " +
                "without recording an experiment assignment. NOT_IN_EXPERIMENT covers retailers outside the " +
                "allocated traffic and carts without a retailer.",
        )
        val PRODUCER_GRAPH_BUCKET = enumLabel<ExperimentBucket>(
            name = "producer_graph_bucket",
            description = "The retailer's ENABLE_CART_UPDATE_PRODUCER_GRAPH_XP_261124 bucket, read without " +
                "recording an experiment assignment. NOT_IN_EXPERIMENT covers retailers outside the allocated " +
                "traffic, retailers whose cart updates never read the experiment because " +
                "SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123 is off for them, and carts without a retailer.",
        )
        val SKIP_FETCH_AUTO_RESOLUTION_BUCKET = enumLabel<ExperimentBucket>(
            name = "skip_fetch_auto_resolution_bucket",
            description = "The retailer's SKIP_AUTO_RESOLUTION_ON_CART_FETCHES_XP_261211 bucket, read without " +
                "recording an experiment assignment. NOT_IN_EXPERIMENT covers retailers outside the allocated " +
                "traffic and carts without a retailer.",
        )
    }

    fun record(
        skipRefetchAutoResolutionBucket: ExperimentBucket,
        producerGraphBucket: ExperimentBucket,
        skipFetchAutoResolutionBucket: ExperimentBucket,
    ) {
        increment(
            Labels.SKIP_REFETCH_AUTO_RESOLUTION_BUCKET withValue skipRefetchAutoResolutionBucket,
            Labels.PRODUCER_GRAPH_BUCKET withValue producerGraphBucket,
            Labels.SKIP_FETCH_AUTO_RESOLUTION_BUCKET withValue skipFetchAutoResolutionBucket,
        )
    }
}
