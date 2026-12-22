package com.faire.search

import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.ONE_COLUMN
import com.faire.layout.page_template.PageTemplates.PageTemplate
import com.faire.layout.page_template.PageTemplates.PageTemplate.LayoutTemplate
import com.faire.layout.page_template.PageTemplates.PageTemplate.RowTemplate
import com.faire.layout.page_template.PageTemplates.RowComponent
import com.faire.layout.page_template.ProductSearchPageTemplateUtils
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SEARCH_IRRELEVANCE_CAROUSEL_LINE_BOTTOM
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SEARCH_IRRELEVANCE_CAROUSEL_LINE_TOP
import com.faire.layout.page_template.utils.ProductSearchPageTemplateGridEndRefinementUtils.SEARCH_GRID_END_REFINEMENT_CARDS_DESKTOP_PREFIX
import com.faire.layout.page_template.utils.ProductSearchPageTemplateGridEndRefinementUtils.SEARCH_GRID_END_REFINEMENT_CARDS_LINE_BOTTOM
import com.faire.layout.page_template.utils.ProductSearchPageTemplateGridEndRefinementUtils.SEARCH_GRID_END_REFINEMENT_CARDS_LINE_TOP
import com.faire.layout.page_template.utils.ProductSearchPageTemplateGridEndRefinementUtils.SEARCH_GRID_END_REFINEMENT_CARDS_MOBILE_PREFIX
import com.faire.layout.page_template.utils.ProductSearchPageTemplateGridEndRefinementUtils.SEARCH_GRID_END_REFINEMENT_CARDS_PREFIX
import com.faire.proto.data.DividerComponent
import com.faire.proto.data.ProductTileScreenContainer
import com.faire.proto.data.WebClientSize

internal object SearchSectionDividers {
    enum class FramedSection(
        val rowNamePrefixes: Set<String>,
        val topDividerName: String,
        val bottomDividerName: String,
    ) {
        IRRELEVANCE_CAROUSEL(
            rowNamePrefixes = setOf(ProductTileScreenContainer.SEARCH_PRODUCT_RESULTS_IRRELEVANCE_PRODUCTS.name),
            topDividerName = SEARCH_IRRELEVANCE_CAROUSEL_LINE_TOP,
            bottomDividerName = SEARCH_IRRELEVANCE_CAROUSEL_LINE_BOTTOM,
        ),
        GRID_END_REFINEMENT_CARDS(
            rowNamePrefixes = setOf(
                SEARCH_GRID_END_REFINEMENT_CARDS_MOBILE_PREFIX,
                SEARCH_GRID_END_REFINEMENT_CARDS_DESKTOP_PREFIX,
                SEARCH_GRID_END_REFINEMENT_CARDS_PREFIX,
            ),
            topDividerName = SEARCH_GRID_END_REFINEMENT_CARDS_LINE_TOP,
            bottomDividerName = SEARCH_GRID_END_REFINEMENT_CARDS_LINE_BOTTOM,
        ),
        ;

        fun contains(row: RowTemplate): Boolean {
            val component = row.components.firstOrNull() ?: return false
            val prefixes = component.componentNamePrefixes ?: setOfNotNull(component.componentNamePrefix)
            return prefixes.any { it in rowNamePrefixes }
        }
    }

    private val dividerNames = FramedSection.entries.flatMapTo(mutableSetOf()) {
        listOf(it.topDividerName, it.bottomDividerName)
    }

    fun addDividerRows(
        template: PageTemplate<*>,
        viewportsBySection: Map<FramedSection, Set<WebClientSize>>,
    ): PageTemplate<*> {
        if (viewportsBySection.isEmpty()) return template
        return ProductSearchPageTemplateUtils.augmentTemplate(
            template = template,
            transforms = listOf { rows, viewport ->
                val sections = viewportsBySection.filterValues { viewport in it }.keys
                rows?.let { addDividerRows(it, sections) }
            },
        )
    }

    fun dividerViewportsByName(layoutTemplate: LayoutTemplate): Map<String, List<WebClientSize>> {
        val rowsByViewport = listOfNotNull(
            layoutTemplate.mobileAndAbove?.let { WebClientSize.MOBILE to it },
            layoutTemplate.tabletAndAbove?.let { WebClientSize.TABLET to it },
            layoutTemplate.desktopAndAbove?.let { WebClientSize.DESKTOP to it },
            layoutTemplate.xLargeAndAbove?.let { WebClientSize.XLARGE_DESKTOP to it },
        )
        val viewportsByName = mutableMapOf<String, MutableList<WebClientSize>>()
        for ((viewport, rows) in rowsByViewport) {
            for (row in rows) {
                val name = row.components.singleOrNull()?.componentNamePrefix?.takeIf { it in dividerNames } ?: continue
                viewportsByName.getOrPut(name) { mutableListOf() }.add(viewport)
            }
        }
        return viewportsByName
    }

    private fun addDividerRows(rows: List<RowTemplate>, sections: Set<FramedSection>): List<RowTemplate> {
        if (sections.isEmpty()) return rows
        return buildList {
            for ((index, row) in rows.withIndex()) {
                val section = sections.firstOrNull { it.contains(row) }
                if (section == null) {
                    add(row)
                    continue
                }
                val startsSection = rows.getOrNull(index - 1)?.let(section::contains) != true
                if (startsSection && lastOrNull()?.isDivider() != true) {
                    add(dividerRow(section.topDividerName))
                }
                add(row)
                val endsSection = rows.getOrNull(index + 1)?.let(section::contains) != true
                if (endsSection) {
                    add(dividerRow(section.bottomDividerName))
                }
            }
        }
    }

    private fun RowTemplate.isDivider(): Boolean =
        components.singleOrNull()?.getType() == RowComponent.Type.DIVIDER

    private fun dividerRow(name: String): RowTemplate {
        return RowTemplate(
            rowVariant = ONE_COLUMN,
            components = listOf(RowComponent(component = DividerComponent, componentNamePrefix = name)),
        )
    }
}
