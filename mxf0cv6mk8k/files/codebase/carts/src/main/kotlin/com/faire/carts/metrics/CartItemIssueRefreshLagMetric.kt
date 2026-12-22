package com.faire.carts.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import java.time.Duration

internal object CartItemIssueRefreshLagMetric : LongDistributionMetric<CartItemIssueRefreshLagMetric>(
    MetricDefinition(
        name = "faire.carts.cart_item_issue_refresh.lag",
        description = "Time from publishing a ForceRefreshCartJob after a cart update commits to the job saving the " +
            "recalculated cart item issues. Until then, the cart shows the issues from before the update.",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.CART,
        labels = listOf(
            Labels.SCOPE,
        ),
    ),
) {
    enum class Scope {
        CART,
        BRAND_CART,
        CART_ITEMS,
    }

    object Labels : MetricLabels<CartItemIssueRefreshLagMetric>() {
        val SCOPE = enumLabel<Scope>(
            name = "scope",
            description = "What the job refreshed: the whole cart, one brand cart, or the given items of one brand cart.",
        )
    }

    fun record(scope: Scope, lag: Duration) {
        record(lag.toMillis(), Labels.SCOPE withValue scope)
    }
}
