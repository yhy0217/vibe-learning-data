package com.faire.carts.issues

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object RecalculateCartItemIssueEventMetric : LongDistributionMetric<RecalculateCartItemIssueEventMetric>(
    MetricDefinition(
        name = "faire.cart.recalculate_cart_item_issue_event.count",
        description = "Generated event count based on the parent entity type",
        unit = MetricUnit.EVENT,
        productArea = ProductArea.CART,
        labels = listOf(
            Labels.ENTITY_NAME,
        ),
    ),
) {
    object Labels : MetricLabels<RecalculateCartItemIssueEventMetric>() {
        val ENTITY_NAME = stringLabel(
            name = "entity_name",
            description = "Parent entity type",
        )
        // TODO: Add more labels if needed
    }
}
