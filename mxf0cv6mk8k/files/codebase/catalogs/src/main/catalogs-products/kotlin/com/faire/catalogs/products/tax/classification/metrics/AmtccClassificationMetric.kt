package com.faire.catalogs.products.tax.classification.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object AmtccClassificationMetric : LongCounterMetric<AmtccClassificationMetric>(
    MetricDefinition(
        name = "faire.catalogs.amtcc_classification.event",
        description = "Counts AMTCC classification pipeline events by operation and result.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.TAXES,
        labels = listOf(
            Labels.OPERATION,
            Labels.RESULT,
        ),
    ),
) {
    enum class Operation {
        SFTP_UPLOAD,
        SFTP_DOWNLOAD,
        SFTP_LIST,
        VALIDATION,
        PERSIST_PRODUCT_OPTION,
        PERSIST_CATEGORY,
        BATCH_PROCESSING, // not yet implemented, saves code change if implemented later on
    }

    enum class Result {
        SUCCESS,
        FAILURE,
        SKIP,
    }

    object Labels : MetricLabels<AmtccClassificationMetric>() {
        val OPERATION = enumLabel<Operation>("operation")
        val RESULT = enumLabel<Result>("result")
    }
}
