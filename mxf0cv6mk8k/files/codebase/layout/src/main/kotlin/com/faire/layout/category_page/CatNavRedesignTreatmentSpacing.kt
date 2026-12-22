package com.faire.layout.category_page

import com.faire.category.CategoryTree
import com.faire.core.session.RequestInformation
import com.faire.layout.page_template.CatNavPageResolver
import com.faire.proto.data.Component
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing

private const val VISUAL_NAV_COMPONENT_TYPE = "TWO_ROW_IMAGE_FAN_TILE_CAROUSEL"
private const val TITLE_COMPONENT_TYPE = "TITLE_COMPONENT"

private val TREATMENT_TITLE_TOP_SPACING = ResponsiveSpacing(mobileAndAbove = Spacing.XS, tabletAndAbove = Spacing.S)

/**
 * Spacing for treatment users of the CatNav redesign on web category pages. The visual nav tiles lose their bottom
 * padding and the title component, which renders the breadcrumb above the title, gets a tighter top padding. The top
 * stack's row gap is dropped by the page-template compiler for the same pages. Seasonal hubs keep the defaults.
 */
internal object CatNavRedesignTreatmentSpacing {
    fun isTreatmentPage(
        categoryPathIdentifier: String?,
        navigationTree: CategoryTree?,
        requestInformation: RequestInformation?,
        isInTreatment: () -> Boolean,
    ): Boolean = CatNavPageResolver.isEligibleForCatNavRedesign(
        categoryPathIdentifier = categoryPathIdentifier,
        navigationTree = navigationTree,
        requestInformation = requestInformation,
    ) && !CatNavPageResolver.isSeasonalHubPath(categoryPathIdentifier) && isInTreatment()

    fun adjustStyleForTreatment(
        component: Component,
        style: Component.ComponentStyle,
        categoryPathIdentifier: String?,
        navigationTree: () -> CategoryTree?,
        requestInformation: () -> RequestInformation?,
        isInTreatment: () -> Boolean,
    ): Component.ComponentStyle {
        val componentType = component.loggingData?.componentType
        val isVisualNav = component.carouselComponent != null && componentType == VISUAL_NAV_COMPONENT_TYPE
        val isTitle = componentType == TITLE_COMPONENT_TYPE
        if (!isVisualNav && !isTitle) return style
        if (!isTreatmentPage(categoryPathIdentifier, navigationTree(), requestInformation(), isInTreatment)) {
            return style
        }
        return if (isVisualNav) {
            style.copy(bottomSpacing = Spacing.SPACING_NONE, responsiveBottomSpacing = null)
        } else {
            style.copy(topSpacing = null, responsiveTopSpacing = TREATMENT_TITLE_TOP_SPACING)
        }
    }
}
