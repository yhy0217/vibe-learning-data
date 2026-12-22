package com.faire.layout_compiler

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.layout_compiler.LayoutElementCounterMetric.Labels.DISPLAY_PAGE
import com.faire.layout_compiler.LayoutElementCounterMetric.Labels.ON_CLICK_EVENT_NAME
import com.faire.proto.data.LayoutElement

object LayoutElementCounterMetric : LongCounterMetric<LayoutElementCounterMetric>(
    MetricDefinition(
        name = "faire.layout.layout_element.counter",
        description = "Count the number of each layout element on each layout surface",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.RETAILER_LAYOUT_ELEMENTS,
        labels = listOf(
            DISPLAY_PAGE,
            ON_CLICK_EVENT_NAME,
        ),
    ),
) {
    object Labels : MetricLabels<LayoutElementCounterMetric>() {
        val DISPLAY_PAGE = enumLabel<LayoutElement.DisplayPage>(
            name = "display_page",
            description = "The display page of the layout element",
        )
        val ON_CLICK_EVENT_NAME = stringLabelOptional(
            name = "on_click_event_name",
            description = "The ID or the on click event name of the layout element",
        )
    }
}
