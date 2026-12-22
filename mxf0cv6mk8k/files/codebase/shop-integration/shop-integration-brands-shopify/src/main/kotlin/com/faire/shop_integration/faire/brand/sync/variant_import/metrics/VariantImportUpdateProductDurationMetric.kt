package com.faire.shop_integration.faire.brand.sync.variant_import.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.shop_integration.faire.brand.sync.variant_import.VariantImportRequestKind

internal object VariantImportUpdateProductDurationMetric :
    LongDistributionMetric<VariantImportUpdateProductDurationMetric>(
        MetricDefinition(
            name = "faire.shop_integration.variant_import.update_product.duration",
            description = "Latency of each catalogs UpdateProduct request sent by Shopify variant import.",
            unit = MetricUnit.MILLISECOND,
            productArea = ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT,
            labels = listOf(Labels.REQUEST_KIND, Labels.OUTCOME),
        ),
    ) {
    object Labels : MetricLabels<VariantImportUpdateProductDurationMetric>() {
        val REQUEST_KIND = enumLabel<VariantImportRequestKind>("request_kind")
        val OUTCOME = enumLabel<VariantImportUpdateProductOutcome>("outcome")
    }
}
