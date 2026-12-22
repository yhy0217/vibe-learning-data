package com.faire.layout_compiler.page_template

import com.faire.layout.LayoutSectionEnums.ComponentWidths
import com.faire.layout.ResponsiveValue

data class ComponentGroupDisplayConfig(val count: Int, val width: ComponentWidths)

fun display(count: Int, width: ComponentWidths): ComponentGroupDisplayConfig =
    ComponentGroupDisplayConfig(count = count, width = width)

sealed interface ComponentGroup {
    val source: RecommenderSource.Source
}

data class FlowComponentGroup(
    override val source: RecommenderSource.Source,
    val responsive: ResponsiveValue<ComponentGroupDisplayConfig>,
) : ComponentGroup

data class StackComponentGroup(
    override val source: RecommenderSource.Source,
    val maxComponents: ResponsiveValue<Int>,
) : ComponentGroup
