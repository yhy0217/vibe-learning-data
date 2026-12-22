package com.faire.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.proto.observability.MetricUnit

/**
 * Track free displays post cart update verification run time
 */
internal object VerifyFreeDisplayPostUpdateMetric : LongDistributionMetric<VerifyFreeDisplayPostUpdateMetric>(
    MetricDefinition(
        name = "faire.carts.verify_free_displays_post_cart_update",
        description = "track execution time for free displays post cart update verification",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.CART,
    ),
)
