package com.faire.catalogs.bulk_products.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.observability.metrics.labelsOf
import com.faire.core.proto.observability.MetricUnit

internal object BulkProductImportRunCompletedMetric :
    LongCounterMetric<BulkProductImportRunCompletedMetric>(
        MetricDefinition(
            name = "faire.brand_bulk_products.import_run_completed",
            description = "Bulk product import runs that reached COMPLETE, by result",
            unit = MetricUnit.OCCURRENCE,
            productArea = ProductArea.BULK_PRODUCT_UPLOAD,
            labels = listOf(Labels.RESULT),
            sharedLabels = labelsOf(
                BulkProductImportRunLabelScope.Labels.IMPORT_TYPE,
                BulkProductImportRunLabelScope.Labels.MODE,
                BulkProductImportRunLabelScope.Labels.LINESHEET_TYPE,
            ),
        ),
    ),
    BulkProductImportRunLabelScope {
    enum class Result {
        NO_ERRORS,
        SOME_PRODUCTS_ERRORED,
        ALL_PRODUCTS_ERRORED,
        FILE_INVALID,
    }

    object Labels : MetricLabels<BulkProductImportRunCompletedMetric>() {
        val RESULT = enumLabel<Result>(
            name = "result",
            description = "Whether any or all products in the run errored",
        )
    }
}
