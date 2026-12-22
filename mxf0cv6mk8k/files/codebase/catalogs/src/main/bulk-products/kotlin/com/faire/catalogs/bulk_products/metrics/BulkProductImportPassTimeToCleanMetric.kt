package com.faire.catalogs.bulk_products.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object BulkProductImportPassTimeToCleanMetric : LongDistributionMetric<BulkProductImportPassTimeToCleanMetric>(
    MetricDefinition(
        name = "faire.brand_bulk_products.import_pass.time_to_clean",
        description = "Elapsed milliseconds from the start of a clean dry-run pass until it completes.",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.BULK_PRODUCT_UPLOAD,
        labels = listOf(
            Labels.CALLER,
            Labels.REQUISITION_TYPE,
        ),
    ),
) {
    object Labels : MetricLabels<BulkProductImportPassTimeToCleanMetric>() {
        val CALLER = enumLabel<BulkProductImportPassMetric.Caller>(
            name = "caller",
            description = "Who initiated the import run",
        )
        val REQUISITION_TYPE = enumLabel<BulkProductImportPassMetric.RequisitionType>(
            name = "requisition_type",
            description = "Type of brand catalog update requisition linked to the import run",
        )
    }
}
