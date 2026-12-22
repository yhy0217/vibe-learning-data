package com.faire.catalogs.products.tax.classification.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object AmtccValidationMetric : LongCounterMetric<AmtccValidationMetric>(
    MetricDefinition(
        name = "faire.catalogs.amtcc_classification.validation",
        description = "Counts AMTCC row-level validation outcomes by file type and result.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.TAXES,
        labels = listOf(
            Labels.FILE_TYPE,
            Labels.OUTCOME,
        ),
    ),
) {
    enum class FileType {
        PRODUCT_OPTION,
        CATEGORY,
    }

    enum class Outcome {
        VALID,
        INVALID,
    }

    object Labels : MetricLabels<AmtccValidationMetric>() {
        val FILE_TYPE = enumLabel<FileType>("file_type")
        val OUTCOME = enumLabel<Outcome>("outcome")
    }
}
