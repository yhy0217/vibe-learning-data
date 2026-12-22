package com.faire.carts.metrics

import com.faire.carts.issues.CartItemIssueAttribution
import com.faire.carts.issues.CartItemIssueLookupScope
import com.faire.carts.issues.CartItemIssueOrigin
import com.faire.carts.issues.CartItemIssueTriggerSource
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.DoubleCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.proto.data.CartItemIssue

internal enum class CartItemIssuePipelineStage {
    IDENTIFY_JOB,
    EMITTED_CANDIDATE,
    RECALCULATION_BATCH,
    PROCESSED_ITEM,
    TICKET_SCHEDULED,
    SHADOW_NO_PRICE_WIDENING,
    SHADOW_PRICE_UNCHANGED_OR_UNUSED_REGION,
    SHADOW_NO_STOCK_TRANSITION,
    SHADOW_COMPARISON_FAILED,
}

internal enum class CartItemIssueDbCostStage {
    IDENTIFY_QUERY,
    IDENTIFY_TRANSACTION,
    SHADOW_PRICE_QUERY,
    SHADOW_PRICE_TRANSACTION,
    RECALCULATION_QUERY,
    RECALCULATION_TRANSACTION,
    RECALCULATION_LOAD_QUERY,
    RECALCULATION_LOAD_WALL,
    RECALCULATION_RESTRICTIONS_QUERY,
    RECALCULATION_RESTRICTIONS_WALL,
    RECALCULATION_STOCK_PRICE_QUERY,
    RECALCULATION_STOCK_PRICE_WALL,
    RECALCULATION_OTHER_VALIDATORS_QUERY,
    RECALCULATION_OTHER_VALIDATORS_WALL,
    RECALCULATION_PERSISTENCE_QUERY,
    RECALCULATION_PERSISTENCE_WALL,
}

internal enum class CartItemIssueReasonChange {
    CREATED,
    DELETED,
    UNCHANGED,
}

internal object CartItemIssuePipelineMetric : DoubleCounterMetric<CartItemIssuePipelineMetric>(
    MetricDefinition(
        name = "faire.carts.cart_item_issue_pipeline.count",
        description = "Work across the cart item issue pipeline, split by trigger and lookup scope before deduplication.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.CART,
        labels = listOf(Labels.STAGE, Labels.SOURCE, Labels.SCOPE, Labels.BATCH_SOURCE),
    ),
) {
    object Labels : MetricLabels<CartItemIssuePipelineMetric>() {
        val STAGE = enumLabel<CartItemIssuePipelineStage>("stage")
        val SOURCE = enumLabel<CartItemIssueTriggerSource>("source")
        val SCOPE = enumLabel<CartItemIssueLookupScope>("scope")
        val BATCH_SOURCE = enumLabel<CartItemIssueTriggerSource>("batch_source")
    }

    fun record(stage: CartItemIssuePipelineStage, value: Int, attribution: CartItemIssueMetricAttribution) {
        if (value == 0) return
        attribution.forEachShare(value.toDouble()) { origin, batchSource, share ->
            record(
                share,
                Labels.STAGE withValue stage,
                Labels.SOURCE withValue origin.source,
                Labels.SCOPE withValue origin.scope,
                Labels.BATCH_SOURCE withValue batchSource,
            )
        }
    }
}

internal object CartItemIssueDbCostMetric : DoubleCounterMetric<CartItemIssueDbCostMetric>(
    MetricDefinition(
        name = "faire.carts.cart_item_issue_pipeline.db_time",
        description = "Cumulative JDBC statement and transaction wall time in the cart item issue pipeline.",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.CART,
        labels = listOf(Labels.STAGE, Labels.SOURCE, Labels.SCOPE, Labels.BATCH_SOURCE),
    ),
) {
    object Labels : MetricLabels<CartItemIssueDbCostMetric>() {
        val STAGE = enumLabel<CartItemIssueDbCostStage>("stage")
        val SOURCE = enumLabel<CartItemIssueTriggerSource>("source")
        val SCOPE = enumLabel<CartItemIssueLookupScope>("scope")
        val BATCH_SOURCE = enumLabel<CartItemIssueTriggerSource>("batch_source")
    }

    fun record(stage: CartItemIssueDbCostStage, elapsedNanos: Long, attribution: CartItemIssueMetricAttribution) {
        attribution.forEachShare(elapsedNanos / 1_000_000.0) { origin, batchSource, share ->
            record(
                share,
                Labels.STAGE withValue stage,
                Labels.SOURCE withValue origin.source,
                Labels.SCOPE withValue origin.scope,
                Labels.BATCH_SOURCE withValue batchSource,
            )
        }
    }
}

internal object CartItemIssueReasonChangeMetric : DoubleCounterMetric<CartItemIssueReasonChangeMetric>(
    MetricDefinition(
        name = "faire.carts.cart_item_issue_pipeline.reason_change",
        description = "Committed cart item issue creates, deletes, and unchanged issues, split by reason and trigger.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.CART,
        labels = listOf(Labels.REASON, Labels.CHANGE, Labels.SOURCE, Labels.SCOPE, Labels.MIXED_BATCH),
    ),
) {
    object Labels : MetricLabels<CartItemIssueReasonChangeMetric>() {
        val REASON = enumLabel<CartItemIssue.Reason>("reason")
        val CHANGE = enumLabel<CartItemIssueReasonChange>("change")
        val SOURCE = enumLabel<CartItemIssueTriggerSource>("source")
        val SCOPE = enumLabel<CartItemIssueLookupScope>("scope")
        val MIXED_BATCH = booleanLabel("mixed_batch")
    }

    fun record(
        reason: CartItemIssue.Reason,
        change: CartItemIssueReasonChange,
        value: Int,
        attribution: CartItemIssueMetricAttribution,
    ) {
        attribution.forEachShare(value.toDouble()) { origin, batchSource, share ->
            record(
                share,
                Labels.REASON withValue reason,
                Labels.CHANGE withValue change,
                Labels.SOURCE withValue origin.source,
                Labels.SCOPE withValue origin.scope,
                Labels.MIXED_BATCH withValue (batchSource == CartItemIssueTriggerSource.MIXED),
            )
        }
    }
}

internal class CartItemIssueMetricAttribution(attributions: Iterable<CartItemIssueAttribution>) {
    private val byOrigin = CartItemIssueAttribution.combine(attributions)
    private val totalWeight = byOrigin.sumOf { it.weight }
    private val batchSource = byOrigin.map { it.origin.source }.distinct().singleOrNull() ?: CartItemIssueTriggerSource.MIXED

    fun forEachShare(
        value: Double,
        record: (origin: CartItemIssueOrigin, batchSource: CartItemIssueTriggerSource, share: Double) -> Unit,
    ) {
        for ((origin, weight) in byOrigin) {
            record(origin, batchSource, value * weight / totalWeight)
        }
    }
}
