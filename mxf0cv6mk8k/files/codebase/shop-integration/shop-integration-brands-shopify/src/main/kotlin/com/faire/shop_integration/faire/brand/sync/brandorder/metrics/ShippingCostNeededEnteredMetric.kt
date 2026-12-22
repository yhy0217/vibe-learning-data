package com.faire.shop_integration.faire.brand.sync.brandorder.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.proto.observability.MetricUnit

internal object ShippingCostNeededEnteredMetric : LongCounterMetric<ShippingCostNeededEnteredMetric>(
    MetricDefinition(
        name = "faire.shop_integration.shipping_cost_needed.entered",
        description = "Orders entering Shipping Cost Needed.",
        unit = MetricUnit.OCCURRENCE,
        productArea = ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC,
    ),
)
