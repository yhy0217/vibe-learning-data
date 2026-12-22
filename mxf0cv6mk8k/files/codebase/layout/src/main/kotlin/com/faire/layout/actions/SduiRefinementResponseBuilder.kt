package com.faire.layout.actions

import com.faire.proto.data.FilterSection
import com.faire.proto.data.RefinementBar
import com.faire.proto.data.RefinementContainer
import com.faire.proto.data.RefinementMenu
import com.faire.proto.data.RefinementSection
import com.faire.proto.data.WebClientSize
import com.faire.search.filters.RefinementIds

/**
 * Splits a [RefinementContainer] into the sidebar [RefinementMenu] and horizontal [RefinementBar].
 *
 * SORTING renders per surface. When sortingRendersInBar is true, it stays a popover pill in the bar gated to
 * desktop viewports, and its menu section is gated to the mobile/tablet modal so the two do not duplicate.
 * When sortingRendersInBar is false, the pill is dropped from the bar entirely and the menu section carries no
 * viewport restriction so it renders on every client size, including both desktop buckets.
 *
 * The remaining pills populate the bar and the [FilterSection.FieldName.QUICK_TOGGLES] pill-list section, which
 * leads the modal above the sorting single-select. Field names in fieldNamesExcludedFromMenu render in the bar
 * only and are left out of the QUICK_TOGGLES section (used by the brand page for its category navigation pills,
 * which are always visible in the bar).
 */
internal object SduiRefinementResponseBuilder {
    private val MODAL_VIEWPORTS = listOf(WebClientSize.MOBILE, WebClientSize.TABLET)
    private val SORT_PILL_VIEWPORTS = listOf(WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP)
    private val ALL_VIEWPORTS = listOf<WebClientSize>()

    data class MenuAndBar(
        val menu: RefinementMenu,
        val bar: RefinementBar,
    )

    fun build(
        refinementContainer: RefinementContainer,
        fieldNamesExcludedFromMenu: Set<FilterSection.FieldName> = setOf(),
        sortingRendersInBar: Boolean = true,
    ): MenuAndBar {
        val sortingPill = refinementContainer.refinementPills
            .firstOrNull { it.fieldName == FilterSection.FieldName.SORTING }
        val quickTogglePills = refinementContainer.refinementPills
            .filter {
                it.fieldName != FilterSection.FieldName.SORTING && it.fieldName !in fieldNamesExcludedFromMenu
            }

        val sortingSection = sortingPill?.popover?.section?.copy(
            viewports = if (sortingRendersInBar) MODAL_VIEWPORTS else ALL_VIEWPORTS,
        )
        val quickTogglesSection = quickTogglePills.takeIf { it.isNotEmpty() }?.let {
            RefinementSection(
                refinementPillList = RefinementSection.RefinementPillList(refinementPills = it),
                fieldName = FilterSection.FieldName.QUICK_TOGGLES,
                id = RefinementIds.section(FilterSection.FieldName.QUICK_TOGGLES),
                viewports = MODAL_VIEWPORTS,
            )
        }
        val menuSections = listOfNotNull(quickTogglesSection, sortingSection) +
            refinementContainer.refinementSections

        val barPills = refinementContainer.refinementPills.mapNotNull { pill ->
            when {
                pill.fieldName != FilterSection.FieldName.SORTING -> pill
                sortingRendersInBar -> pill.copy(viewports = SORT_PILL_VIEWPORTS)
                else -> null
            }
        }

        return MenuAndBar(
            menu = RefinementMenu(sections = menuSections),
            bar = RefinementBar(refinementPills = barPills),
        )
    }
}
