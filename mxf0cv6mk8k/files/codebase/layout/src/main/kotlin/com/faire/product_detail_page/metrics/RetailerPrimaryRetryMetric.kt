package com.faire.product_detail_page.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object RetailerPrimaryRetryMetric : LongCounterMetric<RetailerPrimaryRetryMetric>(
    MetricDefinition(
        name = "faire.layout.product_detail_page.retailer_primary_retry",
        description = "Counts retailer retries after a follower miss by endpoint and whether the primary found the row.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.PRODUCT_PAGE,
        labels = listOf(Labels.ENDPOINT, Labels.RECOVERED),
    ),
) {
    enum class Endpoint {
        PRODUCT_DETAIL_PAGE,
        PRODUCT_PROMO_MESSAGES,
    }

    object Labels : MetricLabels<RetailerPrimaryRetryMetric>() {
        val ENDPOINT = enumLabel<Endpoint>("endpoint")
        val RECOVERED = booleanLabel("recovered")
    }
}
