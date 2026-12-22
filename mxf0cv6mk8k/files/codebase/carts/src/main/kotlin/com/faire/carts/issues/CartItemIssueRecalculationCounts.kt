package com.faire.carts.issues

import com.faire.carts.metrics.CartItemIssueMetricAttribution
import com.faire.carts.metrics.CartItemIssuePipelineMetric
import com.faire.carts.metrics.CartItemIssuePipelineStage
import com.faire.carts.metrics.CartItemIssueReasonChange
import com.faire.carts.metrics.CartItemIssueReasonChangeMetric
import com.faire.proto.data.CartItemIssue

internal class CartItemIssueRecalculationCounts {
    private val byChange = mutableMapOf<Pair<CartItemIssueReasonChange, CartItemIssue.Reason>, Int>()
    var ticketsScheduled = 0

    fun add(change: CartItemIssueReasonChange, reason: CartItemIssue.Reason) {
        val key = change to reason
        byChange[key] = (byChange[key] ?: 0) + 1
    }

    fun record(attribution: CartItemIssueMetricAttribution) {
        CartItemIssuePipelineMetric.record(CartItemIssuePipelineStage.TICKET_SCHEDULED, ticketsScheduled, attribution)
        for ((key, count) in byChange) {
            val (change, reason) = key
            CartItemIssueReasonChangeMetric.record(reason, change, count, attribution)
        }
    }
}
