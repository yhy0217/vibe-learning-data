package com.faire.carts.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.proto.observability.MetricUnit

internal object BackInStockItemMissingProductDataMetric : LongCounterMetric<BackInStockItemMissingProductDataMetric>(
    MetricDefinition(
        name = "faire.carts.back_in_stock_item.missing_product_data",
        description = "Counts each line of a candidate brand cart that a back-in-stock cart item lookup left out " +
            "of its cart data because the line's product or option row is missing. The line counts as an " +
            "unavailable item of its brand cart instead of failing the lookup.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.PRODUCT_PURCHASABILITY,
    ),
)
