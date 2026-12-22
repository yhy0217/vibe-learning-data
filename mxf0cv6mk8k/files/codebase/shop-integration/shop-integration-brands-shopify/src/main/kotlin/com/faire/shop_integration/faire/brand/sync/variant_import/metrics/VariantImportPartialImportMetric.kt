package com.faire.shop_integration.faire.brand.sync.variant_import.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object VariantImportPartialImportMetric : LongCounterMetric<VariantImportPartialImportMetric>(
    MetricDefinition(
        name = "faire.shop_integration.variant_import.partial_import",
        description = """
            Batched Shopify variant imports that stopped after catalogs applied at least one UpdateProduct batch
            but not all of them, leaving the Faire product partly imported.
        """.trimIndent(),
        unit = MetricUnit.OCCURRENCE,
        productArea = ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT,
        labels = listOf(Labels.STOP_REASON),
    ),
) {
    enum class StopReason {
        TRANSIENT_FAILURE,
        ERROR,
        EXCEPTION,
    }

    object Labels : MetricLabels<VariantImportPartialImportMetric>() {
        val STOP_REASON = enumLabel<StopReason>("stop_reason")
    }
}
