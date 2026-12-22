package com.faire.layout.page_template.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.layout.page_template.metrics.SDUIComponentsRenderedMetric.Labels.COMPONENT_CLASS
import com.faire.layout.page_template.metrics.SDUIComponentsRenderedMetric.Labels.IS_UNUSED
import com.faire.layout.page_template.metrics.SDUIComponentsRenderedMetric.Labels.TEMPLATE_NAME
import com.faire.layout.page_template.metrics.SDUIComponentsRenderedMetric.Labels.VIEWPORT
import com.faire.proto.data.WebClientSize

internal object SDUIComponentsRenderedMetric : LongCounterMetric<SDUIComponentsRenderedMetric>(
    MetricDefinition(
        name = "faire.layout.sdui.components_rendered",
        description = "Track components that pass through the PageTemplates renderer",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.SDUI,
        labels = listOf(
            VIEWPORT,
            TEMPLATE_NAME,
            COMPONENT_CLASS,
            IS_UNUSED,
        ),
    ),
) {
    object Labels : MetricLabels<SDUIComponentsRenderedMetric>() {
        val VIEWPORT = enumLabel<WebClientSize>(
            name = "viewport",
            description = "The viewport size for the component",
        )
        val TEMPLATE_NAME = stringLabelOptional(
            name = "template_name",
            description = "The template name",
        )
        val COMPONENT_CLASS = stringLabel(
            name = "component_class",
            description = "The KClass simple name of the component",
        )
        val IS_UNUSED = booleanLabel(
            name = "is_unused",
            description = "Whether the component targets this viewport but isn't in the layout. " +
                "An unused component is not rendered, and is potentially an error.",
        )
    }
}
