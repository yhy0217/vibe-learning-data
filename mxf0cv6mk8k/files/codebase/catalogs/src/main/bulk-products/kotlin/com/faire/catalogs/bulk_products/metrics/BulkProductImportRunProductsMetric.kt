package com.faire.catalogs.bulk_products.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.observability.metrics.labelsOf
import com.faire.core.proto.observability.MetricUnit

internal object BulkProductImportRunProductsMetric :
    LongCounterMetric<BulkProductImportRunProductsMetric>(
        MetricDefinition(
            name = "faire.brand_bulk_products.import_run_products",
            description = "Products in bulk product import runs that reached COMPLETE, by outcome",
            unit = MetricUnit.OCCURRENCE,
            productArea = ProductArea.BULK_PRODUCT_UPLOAD,
            labels = listOf(Labels.OUTCOME),
            sharedLabels = labelsOf(
                BulkProductImportRunLabelScope.Labels.IMPORT_TYPE,
                BulkProductImportRunLabelScope.Labels.MODE,
                BulkProductImportRunLabelScope.Labels.LINESHEET_TYPE,
            ),
        ),
    ),
    BulkProductImportRunLabelScope {
    enum class Outcome {
        CREATED,
        CREATED_DRAFT,
        UPDATED,
        UNCHANGED,
        DELETED,
        ERROR,
        WARNING,
        LISTING_QUALITY_ISSUE,
    }

    object Labels : MetricLabels<BulkProductImportRunProductsMetric>() {
        val OUTCOME = enumLabel<Outcome>(
            name = "outcome",
            description = "What happened to the product. WARNING and LISTING_QUALITY_ISSUE overlap the other outcomes",
        )
    }
}
