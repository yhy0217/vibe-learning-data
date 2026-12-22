package com.faire.layout_compiler.page_template

import com.faire.layout.SDUISectionFactory
import com.faire.layout.fillComponentIdentifiers
import com.faire.layout.resolveForViewport
import com.faire.proto.data.ColumnListLayout
import com.faire.proto.data.Section
import com.faire.proto.data.WebClientSize

internal fun renderColumnSection(
    section: TemplateSection.ColumnList,
    consumers: ViewportConsumers,
    sectionPosition: Int,
): Section? {
    val columnsByViewport = viewports().associateWith { section.responsiveColumns.resolveForViewport(it) }
    val componentsByColumn: List<Map<WebClientSize, List<ConsumedComponent>>> =
        (0 until columnsByViewport.values.maxOf { it.size }).map { columnIndex ->
            viewports().associateWith { viewport ->
                val consumer = consumers[viewport]
                val column = columnsByViewport.getValue(viewport).getOrNull(columnIndex)
                    ?: return@associateWith listOf()
                column.sources.flatMap { group -> consumer.consume(group.source, group.maxComponents) }
            }
        }

    val canonicalComponents = buildCanonicalComponents(componentsByColumn)
    if (canonicalComponents.isEmpty()) return null

    val componentIndexMap = buildMap<SourceSlot, Int>(canonicalComponents.size) {
        for ((index, consumed) in canonicalComponents.withIndex()) { put(consumed.slot, index) }
    }

    val responsiveColumns = ColumnListLayout.ResponsiveColumns(
        mobileAndAbove = toNonEmptyColumnList(componentsByColumn, WebClientSize.MOBILE, componentIndexMap),
        tabletAndAbove = toNonEmptyColumnList(componentsByColumn, WebClientSize.TABLET, componentIndexMap),
        desktopAndAbove = toNonEmptyColumnList(componentsByColumn, WebClientSize.DESKTOP, componentIndexMap),
        xLargeAndAbove = toNonEmptyColumnList(componentsByColumn, WebClientSize.XLARGE_DESKTOP, componentIndexMap),
    )

    val columnListLayout = SDUISectionFactory.createColumnListLayout(
        componentSpacing = section.componentSpacing.toResponsiveSpacing(),
        columnSpacing = section.columnSpacing.toResponsiveSpacing(),
        responsiveColumns = responsiveColumns,
    )

    val viewportComponents = flattenByViewport(componentsByColumn)
    val markedComponents = markComponentsWithRequiredForInteractivity(
        components = canonicalComponents,
        viewportComponents = viewportComponents,
        numRequired = section.numComponentsRequiredForInteractivity,
    ).map { it.component }.fillComponentIdentifiers()

    return SDUISectionFactory.createLayoutSection(
        components = markedComponents,
        layout = columnListLayout,
        sectionPosition = sectionPosition,
        isRequiredForInteractivity = section.isRequiredForInteractivity,
        style = section.style,
    )
}

private fun toNonEmptyColumnList(
    componentsByColumn: List<Map<WebClientSize, List<ConsumedComponent>>>,
    viewport: WebClientSize,
    componentIndexMap: Map<SourceSlot, Int>,
): List<ColumnListLayout.Column> =
    componentsByColumn.mapNotNull { byViewport ->
        val indices = byViewport[viewport].orEmpty().mapNotNull { componentIndexMap[it.slot] }
        if (indices.isEmpty()) null else ColumnListLayout.Column(componentIndices = indices)
    }
