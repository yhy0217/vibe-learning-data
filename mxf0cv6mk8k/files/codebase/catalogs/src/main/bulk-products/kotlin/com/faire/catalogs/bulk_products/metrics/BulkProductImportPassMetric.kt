package com.faire.catalogs.bulk_products.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.proto.data.BulkProductImportRun

internal object BulkProductImportPassMetric : LongCounterMetric<BulkProductImportPassMetric>(
    MetricDefinition(
        name = "faire.brand_bulk_products.import_pass",
        description = "Counts completed bulk product import passes by outcome, mode, and caller.",
        unit = MetricUnit.OCCURRENCE,
        productArea = ProductArea.BULK_PRODUCT_UPLOAD,
        labels = listOf(
            Labels.OUTCOME,
            Labels.MODE,
            Labels.CALLER,
            Labels.REQUISITION_TYPE,
        ),
    ),
) {
    enum class Outcome {
        CLEAN,
        ROW_ERRORS,
        FILE_INVALID,
    }

    enum class Caller {
        WORKATO,
        ONBOARDING,
        AGENT,
        BRAND,
    }

    enum class RequisitionType {
        NONE,
        UPDATE_EXISTING_PRODUCTS,
        OTHER,
    }

    object Labels : MetricLabels<BulkProductImportPassMetric>() {
        val OUTCOME = enumLabel<Outcome>(
            name = "outcome",
            description = "Whether the pass completed clean, with row errors, or with a file-level error",
        )
        val MODE = enumLabel<BulkProductImportRun.Mode>(
            name = "mode",
            description = "Whether the pass was a dry run or commit",
        )
        val CALLER = enumLabel<Caller>(
            name = "caller",
            description = "Who initiated the import pass",
        )
        val REQUISITION_TYPE = enumLabel<RequisitionType>(
            name = "requisition_type",
            description = "Type of brand catalog update requisition linked to the import run",
        )
    }
}
