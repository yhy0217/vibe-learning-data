package com.faire.core.jobqueue

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object DebouncedJobCountMetric : LongCounterMetric<DebouncedJobCountMetric>(
    MetricDefinition(
        name = "faire.jobs.debounced",
        description = "The number of debounced jobs in DebouncerJobHandler.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.JOBS,
        labels = listOf(
            Labels.RUN_TYPE,
            Labels.HANDLER_CLASS,
            Labels.ORIGIN,
        ),
    ),
) {
    object Labels : MetricLabels<DebouncedJobCountMetric>() {
        val RUN_TYPE = enumLabel<DebouncerJobHandler.RunType>("run_type")
        val HANDLER_CLASS = classNameLabel("handler_class")
        val ORIGIN = stringLabelOptional("origin")
    }
}
