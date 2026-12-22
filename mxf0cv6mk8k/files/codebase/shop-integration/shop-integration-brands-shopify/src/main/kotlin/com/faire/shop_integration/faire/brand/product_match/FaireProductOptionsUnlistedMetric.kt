package com.faire.shop_integration.faire.brand.product_match

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.proto.observability.MetricUnit

internal object FaireProductOptionsUnlistedMetric : LongCounterMetric<FaireProductOptionsUnlistedMetric>(
    MetricDefinition(
        name = "faire.shop_integration.faire.product_options.unlisted",
        description = "Faire product options removed from sale because their matched POS options were deleted",
        unit = MetricUnit.OCCURRENCE,
        productArea = ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC,
    ),
)
