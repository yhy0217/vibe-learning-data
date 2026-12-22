package com.faire.catalogs.bulk_products.metrics

import com.faire.core.observability.metrics.MetricLabelScope
import com.faire.core.observability.metrics.MetricLabels
import com.faire.proto.data.BulkProductImportRun

internal interface BulkProductImportRunLabelScope : MetricLabelScope {
    object Labels : MetricLabels<BulkProductImportRunLabelScope>() {
        val IMPORT_TYPE = enumLabel<BulkProductImportRun.ImportType>(
            name = "import_type",
            description = "The type of the import run",
        )

        val MODE = enumLabel<BulkProductImportRun.Mode>(
            name = "mode",
            description = "Whether the import run committed changes or was a dry run",
        )

        val LINESHEET_TYPE = enumLabel<BulkProductImportRun.LinesheetConfigType>(
            name = "linesheet_type",
            description = "The spreadsheet template used for the import run",
        )
    }
}
