package com.faire.shop_integration.faire.brand.sync.brandorder.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object ShippingCostNeededLeftMetric : LongCounterMetric<ShippingCostNeededLeftMetric>(
    MetricDefinition(
        name = "faire.shop_integration.shipping_cost_needed.left",
        description = "Orders leaving Shipping Cost Needed, by how the hold ended.",
        unit = MetricUnit.OCCURRENCE,
        productArea = ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC,
        labels = listOf(Labels.HOW),
    ),
) {
    enum class How {
        FORM,
        RESOLVED_ON_FAIRE,
        CANCELED,
        DELIVERED,
        PAYMENT_INITIATED,
        OTHER,
    }

    object Labels : MetricLabels<ShippingCostNeededLeftMetric>() {
        val HOW = enumLabel<How>("how")
    }
}
