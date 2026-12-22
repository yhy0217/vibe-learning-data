package com.faire.catalogs.brand.invoices.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object BrandInvoiceBlockedDeletionMetric : LongCounterMetric<BrandInvoiceBlockedDeletionMetric>(
    MetricDefinition(
        name = "faire.catalogs.brand_invoice.blocked_deletion",
        description = "Counts product and product-option deletion attempts blocked because the entity " +
            "is on a pending (unconfirmed) brand invoice.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.BRAND_INVOICES,
        labels = listOf(
            Labels.LEVEL,
        ),
    ),
) {
    enum class Level {
        PRODUCT,
        PRODUCT_OPTION,
    }

    object Labels : MetricLabels<BrandInvoiceBlockedDeletionMetric>() {
        val LEVEL = enumLabel<Level>(
            name = "level",
            description = "Whether the blocked deletion targeted a whole product or a single product option.",
        )
    }
}
