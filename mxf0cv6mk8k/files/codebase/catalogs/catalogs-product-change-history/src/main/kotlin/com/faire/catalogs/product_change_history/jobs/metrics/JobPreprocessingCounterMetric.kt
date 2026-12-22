package com.faire.catalogs.product_change_history.jobs.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object JobPreprocessingCounterMetric : LongCounterMetric<JobPreprocessingCounterMetric>(
    MetricDefinition(
        name = "faire.product_change_history.job_preprocessing.count",
        description = "Counter for jobs entering and exiting the preprocessor, used to track job merging efficiency",
        unit = MetricUnit.JOB,
        productArea = ProductArea.PRODUCT_CHANGE_HISTORY,
        labels = listOf(
            Labels.PROCESSING_STAGE,
        ),
    ),
) {
    enum class ProcessingStage {
        INPUT,
        OUTPUT,
    }

    fun recordInput(count: Int) {
        record(
            count,
            Labels.PROCESSING_STAGE withValue ProcessingStage.INPUT,
        )
    }

    fun recordOutput(count: Int) {
        record(
            count,
            Labels.PROCESSING_STAGE withValue ProcessingStage.OUTPUT,
        )
    }

    object Labels : MetricLabels<JobPreprocessingCounterMetric>() {
        val PROCESSING_STAGE = enumLabel<ProcessingStage>(
            name = "processing_stage",
            description = "Whether this count represents jobs entering (INPUT) or exiting (OUTPUT) the preprocessor",
        )
    }
}
