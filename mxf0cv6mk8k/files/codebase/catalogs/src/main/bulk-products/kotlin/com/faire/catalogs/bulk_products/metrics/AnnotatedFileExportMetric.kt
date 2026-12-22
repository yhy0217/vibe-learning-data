package com.faire.catalogs.bulk_products.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object AnnotatedFileExportMetric : LongCounterMetric<AnnotatedFileExportMetric>(
    MetricDefinition(
        name = "faire.brand_bulk_products.annotated_file.export",
        description = "Requests to download a bulk upload with its import issues, by outcome",
        unit = MetricUnit.OCCURRENCE,
        productArea = ProductArea.BULK_PRODUCT_UPLOAD,
        labels = listOf(Labels.OUTCOME),
    ),
) {
    enum class Outcome {
        GENERATED,
        TOO_LARGE,
        EXPIRED,
        FAILED,
    }

    object Labels : MetricLabels<AnnotatedFileExportMetric>() {
        val OUTCOME = enumLabel<Outcome>(
            name = "outcome",
            description = "Whether the file was generated, over the download size guard, expired or failed",
        )
    }
}
