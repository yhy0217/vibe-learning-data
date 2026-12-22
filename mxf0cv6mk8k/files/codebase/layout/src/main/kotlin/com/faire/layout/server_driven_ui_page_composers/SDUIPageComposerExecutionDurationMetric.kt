package com.faire.layout.server_driven_ui_page_composers

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object SDUIPageComposerExecutionDurationMetric :
    LongDistributionMetric<SDUIPageComposerExecutionDurationMetric>(
        MetricDefinition(
            name = "faire.layout.server_driven_ui_page_composers.execution_duration",
            description = "SDUI page composer store execution duration metric.",
            unit = MetricUnit.MILLISECOND,
            productArea = ProductArea.RETAILER_LAYOUT_ELEMENTS,
            labels = listOf(
                Labels.TASK_NAME,
                Labels.PAGE_COMPOSER_NAME,
            ),
        ),
    ) {
    object Labels : MetricLabels<SDUIPageComposerExecutionDurationMetric>() {
        val TASK_NAME = stringLabel(
            name = "Task Name",
            description = "The name of the task being measured.",
        )

        val PAGE_COMPOSER_NAME = stringLabel(
            name = "Page Composer Name",
            description = "The name of the page composer being measured.",
        )
    }
}
