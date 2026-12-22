package com.faire.layout.page_template

import com.faire.layout.page_template.PageTemplates.PageTemplate.LayoutTemplate
import com.faire.layout.page_template.PageTemplates.PageTemplate.Variant
import com.faire.proto.data.TileWrapperComponent

internal abstract class MobileAppTemplates : TilePageTemplates() {
    /**
     * Mobile app pagination is infinite scroll.
     * Return an empty page template for non-first pages so client stops rendering and show no errors.
     */
    override fun getEmptyPageTemplate(pageNumber: Int): PageTemplate<TileWrapperComponent.Companion> {
        return if (pageNumber == 1) {
            super.getEmptyPageTemplate(pageNumber)
        } else {
            createPageTemplate(
                variant = Variant.MOBILE_APP_NON_FIRST_PAGE_EMPTY_TEMPLATE,
                pageSize = 0,
                layoutTemplate = LayoutTemplate(
                    mobileAndAbove = listOf(),
                    tabletAndAbove = listOf(),
                    desktopAndAbove = listOf(),
                    xLargeAndAbove = listOf(),
                ),
            )
        }
    }
}
