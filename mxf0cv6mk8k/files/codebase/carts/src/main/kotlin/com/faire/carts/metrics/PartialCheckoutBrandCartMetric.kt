package com.faire.carts.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.proto.observability.MetricUnit

internal object PartialCheckoutBrandCartMetric : LongCounterMetric<PartialCheckoutBrandCartMetric>(
    MetricDefinition(
        name = "faire.carts.checkout.partial_brand_cart",
        description = """
            Counts each brand cart that checks out only some of its items because order placement sent the cart item
            tokens it ordered, leaving the rest in the retailer's cart. Saved for later items do not count.
        """.trimIndent(),
        unit = MetricUnit.UNIT,
        productArea = ProductArea.CART,
    ),
)
