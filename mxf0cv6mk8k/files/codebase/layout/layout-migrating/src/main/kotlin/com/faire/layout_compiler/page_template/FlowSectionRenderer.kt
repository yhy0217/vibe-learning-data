package com.faire.layout_compiler.page_template

import com.faire.layout.SDUISectionFactory
import com.faire.layout.fillComponentIdentifiers
import com.faire.layout.resolveForViewport
import com.faire.proto.data.ResponsiveComponentLayoutConfig
import com.faire.proto.data.ResponsiveComponentLayoutConfigs
import com.faire.proto.data.Section
import com.faire.proto.data.WebClientSize

internal fun renderFlowSection(
    section: TemplateSection.Flow,
    consumers: ViewportConsumers,
    sectionPosition: Int,
): Section? {
    val itemsByGroup = section.componentGroups.map { group ->
        viewports().associateWith { viewport ->
            val consumer = consumers[viewport]
            val display = group.responsive.resolveForViewport(viewport)
            consumer.consume(group.source, display.count).map { consumed -> consumed to display.width.width }
        }
    }
    val viewportItems = flattenByViewport(itemsByGroup)

    val canonicalComponents = buildCanonicalComponentsFromPairs(itemsByGroup = itemsByGroup)
    if (canonicalComponents.isEmpty()) return null

    val componentIndexMap = buildMap<SourceSlot, Int>(canonicalComponents.size) {
        for ((index, consumed) in canonicalComponents.withIndex()) { put(consumed.slot, index) }
    }

    val layoutConfigs = ResponsiveComponentLayoutConfigs(
        mobileAndAbove = toLayoutConfigs(viewportItems.getValue(WebClientSize.MOBILE), componentIndexMap),
        tabletAndAbove = toLayoutConfigs(viewportItems.getValue(WebClientSize.TABLET), componentIndexMap),
        desktopAndAbove = toLayoutConfigs(viewportItems.getValue(WebClientSize.DESKTOP), componentIndexMap),
        xLargeAndAbove = toLayoutConfigs(viewportItems.getValue(WebClientSize.XLARGE_DESKTOP), componentIndexMap),
    )

    val flowLayout = SDUISectionFactory.createFlowLayout(
        responsiveComponentLayoutConfigs = layoutConfigs,
        rowSpacing = section.rowSpacing?.toResponsiveSpacing(),
        columnSpacing = section.columnSpacing?.toResponsiveSpacing(),
    )

    val viewportComponents = viewportItems.mapValues { (_, pairs) -> pairs.map { it.first } }
    val markedComponents = markComponentsWithRequiredForInteractivity(
        components = canonicalComponents,
        viewportComponents = viewportComponents,
        numRequired = section.numComponentsRequiredForInteractivity,
    ).map { it.component }.fillComponentIdentifiers()

    return SDUISectionFactory.createLayoutSection(
        components = markedComponents,
        layout = flowLayout,
        sectionPosition = sectionPosition,
        isRequiredForInteractivity = section.isRequiredForInteractivity,
        style = section.style,
    )
}

private fun toLayoutConfigs(
    items: List<Pair<ConsumedComponent, Float>>,
    componentIndexMap: Map<SourceSlot, Int>,
): List<ResponsiveComponentLayoutConfig> =
    items.map { (consumed, width) ->
        ResponsiveComponentLayoutConfig(
            componentIndex = componentIndexMap.getValue(consumed.slot),
            componentWidth = width,
        )
    }
