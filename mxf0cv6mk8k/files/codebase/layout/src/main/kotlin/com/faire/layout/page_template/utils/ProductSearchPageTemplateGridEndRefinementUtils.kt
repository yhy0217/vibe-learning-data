package com.faire.layout.page_template.utils

import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.ONE_COLUMN
import com.faire.layout.page_template.PageTemplates.PageTemplate.RowTemplate
import com.faire.layout.page_template.PageTemplates.RowComponent
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.SpacerComponent

internal object ProductSearchPageTemplateGridEndRefinementUtils {
    const val SEARCH_GRID_END_REFINEMENT_CARDS_PREFIX = "SEARCH_GRID_END_REFINEMENT_CARDS_"
    const val SEARCH_GRID_END_REFINEMENT_CARDS_MOBILE_PREFIX =
        "${SEARCH_GRID_END_REFINEMENT_CARDS_PREFIX}MOBILE_"
    const val SEARCH_GRID_END_REFINEMENT_CARDS_DESKTOP_PREFIX =
        "${SEARCH_GRID_END_REFINEMENT_CARDS_PREFIX}DESKTOP_"
    const val SEARCH_GRID_END_REFINEMENT_CARDS_ASSIGNMENT_SPACER =
        "${SEARCH_GRID_END_REFINEMENT_CARDS_PREFIX}ASSIGNMENT_SPACER"
    const val SEARCH_GRID_END_REFINEMENT_CARDS_LINE_TOP =
        "${SEARCH_GRID_END_REFINEMENT_CARDS_PREFIX}LINE_TOP"
    const val SEARCH_GRID_END_REFINEMENT_CARDS_LINE_BOTTOM =
        "${SEARCH_GRID_END_REFINEMENT_CARDS_PREFIX}LINE_BOTTOM"

    val gridEndRefinementCardsRowTemplates = listOf(
        oneColumnRow(SpacerComponent, SEARCH_GRID_END_REFINEMENT_CARDS_ASSIGNMENT_SPACER),
        oneColumnRow(HeaderComponent, SEARCH_GRID_END_REFINEMENT_CARDS_MOBILE_PREFIX),
        oneColumnRow(HeaderComponent, SEARCH_GRID_END_REFINEMENT_CARDS_DESKTOP_PREFIX),
        oneColumnRow(CarouselComponent, SEARCH_GRID_END_REFINEMENT_CARDS_PREFIX),
    )

    private fun oneColumnRow(component: Any, componentNamePrefix: String): RowTemplate {
        return RowTemplate(
            rowVariant = ONE_COLUMN,
            components = listOf(
                RowComponent(component = component, componentNamePrefix = componentNamePrefix),
            ),
        )
    }
}
