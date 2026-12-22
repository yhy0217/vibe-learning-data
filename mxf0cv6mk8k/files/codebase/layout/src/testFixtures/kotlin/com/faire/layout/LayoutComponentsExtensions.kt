package com.faire.layout

import com.faire.layout.OrderedComponents.ComponentAndWidth
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutComponents
import com.faire.proto.data.ResponsiveComponentLayoutConfig

fun LayoutComponents.getComponentsInRenderedOrder(): OrderedComponents {
    if (layout?.flowLayout != null) {
        val layoutConfig = layout?.flowLayout?.responsiveComponentLayoutConfigs
            ?: return OrderedComponents(listOf(), listOf(), listOf(), listOf())

        return OrderedComponents(
            mobileAndAboveLayout = components.applyLayoutOrdering(layoutConfig.mobileAndAbove),
            tabletAndAboveLayout = components.applyLayoutOrdering(layoutConfig.tabletAndAbove),
            desktopAndAboveLayout = components.applyLayoutOrdering(layoutConfig.desktopAndAbove),
            xLargeAndAboveLayout = components.applyLayoutOrdering(layoutConfig.xLargeAndAbove),
        )
    } else if (layout?.stackLayout != null) {
        // TODO(felix): Add support for StackLayout
        throw NotImplementedError("StackLayout is not yet supported.")
    } else {
        throw NotImplementedError("Unsupported layout type.")
    }
}

private fun List<Component>.applyLayoutOrdering(
    configs: List<ResponsiveComponentLayoutConfig>,
): List<ComponentAndWidth> {
    return configs.map { ComponentAndWidth(this[it.componentIndex!!], it.componentWidth) }
}
