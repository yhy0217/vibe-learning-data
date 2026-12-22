package com.faire.catalogs.bulk_products.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.proto.observability.MetricUnit

internal object AnnotatedFileExportDurationMetric : LongDistributionMetric<AnnotatedFileExportDurationMetric>(
    MetricDefinition(
        name = "faire.brand_bulk_products.annotated_file.export.duration",
        description = "Time to export a bulk upload with its import issues, from the size check to the file, for successful exports",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.BULK_PRODUCT_UPLOAD,
        labels = listOf(),
    ),
)
