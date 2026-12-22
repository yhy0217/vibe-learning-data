package com.faire.layout_compiler.page_template

import com.faire.layout.SDUISectionFactory
import com.faire.layout.fillComponentIdentifiers
import com.faire.layout.resolveForViewport
import com.faire.proto.data.Component
import com.faire.proto.data.Section
import com.faire.proto.data.WebClientSize

internal fun renderStackSection(
    section: TemplateSection.Stack,
    consumers: ViewportConsumers,
    sectionPosition: Int,
): Section? {
    val componentsByGroup = section.componentGroups.map { group ->
        viewports().associateWith { viewport ->
            val consumer = consumers[viewport]
            consumer.consume(group.source, group.maxComponents.resolveForViewport(viewport))
        }
    }
    val viewportComponents = flattenByViewport(componentsByGroup)

    val canonicalComponents = buildCanonicalComponents(componentsByGroup = componentsByGroup)
    if (canonicalComponents.isEmpty()) return null

    // TODO: This is a temporary measure — StackLayout needs a componentConfig field (similar to
    //  FlowLayout's responsiveComponentLayoutConfigs) to declare per-viewport visibility via
    //  component index so that the client can handle it natively without relying on Component.viewports.
    val visibilityComponents = applyViewportVisibility(canonicalComponents, viewportComponents)
    val components = markComponentsWithRequiredForInteractivity(
        components = visibilityComponents,
        viewportComponents = viewportComponents,
        numRequired = section.numComponentsRequiredForInteractivity,
    ).map { it.component }.fillComponentIdentifiers()

    val stackLayout = SDUISectionFactory.createStackLayout(
        rowSpacing = section.rowSpacing.toResponsiveSpacing(),
    )

    return SDUISectionFactory.createLayoutSection(
        components = components,
        layout = stackLayout,
        sectionPosition = sectionPosition,
        isRequiredForInteractivity = section.isRequiredForInteractivity,
        style = section.style,
    )
}

/**
 * For each canonical component, computes the set of viewports it should appear on based on the
 * per-viewport consumption results. Only updates [Component.viewports] when the component has no
 * existing viewport constraint (empty list = show on all viewports).
 */
private fun applyViewportVisibility(
    canonicalComponents: List<ConsumedComponent>,
    viewportComponents: Map<WebClientSize, List<ConsumedComponent>>,
): List<ConsumedComponent> {
    val viewportsBySlot: Map<SourceSlot, List<WebClientSize>> = buildMap {
        for (viewport in viewports()) {
            for (consumed in viewportComponents[viewport].orEmpty()) {
                merge(consumed.slot, listOf(viewport)) { a, b -> a + b }
            }
        }
    }
    return canonicalComponents.map { consumed ->
        val component = consumed.component
        if (component.viewports.isNotEmpty()) {
            consumed
        } else {
            val visibleOn = viewportsBySlot[consumed.slot] ?: listOf()
            if (visibleOn.size == viewports().size) {
                consumed
            } else {
                consumed.copy(component = component.copy(viewports = visibleOn))
            }
        }
    }
}
