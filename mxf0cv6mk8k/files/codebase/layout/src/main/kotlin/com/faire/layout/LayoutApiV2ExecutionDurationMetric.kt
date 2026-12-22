package com.faire.layout

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object LayoutApiV2ExecutionDurationMetric :
    LongDistributionMetric<LayoutApiV2ExecutionDurationMetric>(
        MetricDefinition(
            name = "faire.layout.layout_api_v2.execution_duration",
            description = "Layout API V2 execution duration metric.",
            unit = MetricUnit.MILLISECOND,
            productArea = ProductArea.RETAILER_LAYOUT_ELEMENTS,
            labels = listOf(
                Labels.TASK_NAME,
                Labels.API_NAME,
            ),
        ),
    ) {
    object Labels : MetricLabels<LayoutApiV2ExecutionDurationMetric>() {
        val TASK_NAME = stringLabel(
            name = "Task Name",
            description = "The name of the task being measured.",
        )

        val API_NAME = stringLabel(
            name = "Api Name",
            description = "The name of the layout api being measured.",
        )
    }
}
