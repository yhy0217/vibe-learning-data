package com.faire.catalogs.bulk_products.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.proto.data.BulkProductImportRun

internal object BrandBulkProductsLegacyImportMetric : LongCounterMetric<BrandBulkProductsLegacyImportMetric>(
    MetricDefinition(
        name = "faire.brand_bulk_products.legacy_import",
        description = "Brand bulk product imports using the legacy spreadsheet",
        unit = MetricUnit.OCCURRENCE,
        productArea = ProductArea.BULK_PRODUCT_UPLOAD,

        labels = listOf(
            Labels.IMPORT_TYPE,
            Labels.NEW_DESIGN,
        ),
    ),
) {
    object Labels : MetricLabels<BrandBulkProductsLegacyImportMetric>() {
        val IMPORT_TYPE = enumLabel<BulkProductImportRun.ImportType>(
            name = "import_type",
            description = "The type of import used for the spreadsheet",
        )

        val NEW_DESIGN = booleanLabel(
            name = "new_design",
            description = "Whether the spreadsheet uses the new or legacy design",
        )
    }
}
