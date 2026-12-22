package com.faire.carts.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.proto.observability.MetricUnit

internal object CheckoutLeftBehindCartItemMetric : LongCounterMetric<CheckoutLeftBehindCartItemMetric>(
    MetricDefinition(
        name = "faire.carts.checkout.left_behind_cart_item",
        description = """
            Counts the cart items left in the retailer's cart by a partial brand cart checkout, see
            faire.carts.checkout.partial_brand_cart. Saved for later items do not count.
        """.trimIndent(),
        unit = MetricUnit.ITEM,
        productArea = ProductArea.CART,
    ),
)
