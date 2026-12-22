package com.faire.layout_compiler.step

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.proto.data.LayoutElement

internal object LayoutStepByRecommenderExecutionDurationMetric :
    LongDistributionMetric<LayoutStepByRecommenderExecutionDurationMetric>(
        MetricDefinition(
            name = "faire.layout_compiler.layout_step.execution_duration",
            description = "layout step execution duration metric.",
            unit = MetricUnit.MILLISECOND,
            productArea = ProductArea.RETAILER_LAYOUT_ELEMENTS,
            labels = listOf(
                Labels.STEP_NAME,
                Labels.RECOMMENDER_CLASS_NAME,
                Labels.DISPLAY_PAGE,
            ),
        ),
    ) {
    object Labels : MetricLabels<LayoutStepByRecommenderExecutionDurationMetric>() {
        val STEP_NAME = stringLabel(
            name = "Step Name",
            description = "The step name in layout compiler process.",
        )
        val RECOMMENDER_CLASS_NAME = stringLabel(
            name = "Recommender Class Name",
            description = "The recommender class name in layout compiler process.",
        )
        val DISPLAY_PAGE = enumLabel<LayoutElement.DisplayPage>(
            name = "Display page",
            description = "The display page in layout compiler process.",
        )
    }
}
