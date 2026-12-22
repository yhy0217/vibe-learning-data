package com.faire.layout.page_template

import com.faire.layout.page_template.PageTemplates.PageTemplate.LayoutTemplate
import com.faire.proto.data.TileWrapperComponent

/**
 * Mobile app brand first category page templates.
 * For mobile phones and tablets.
 */
internal class MobileAppBrandFirstCategoryPageTemplates : MobileAppTemplates() {
    override val pageSize = 10

    override val defaultPage: PageTemplate<TileWrapperComponent.Companion> = createPageTemplate(
        layoutTemplate = LayoutTemplate(
            xLargeAndAbove = null,
            desktopAndAbove = null,
            tabletAndAbove = List(10) { oneColumnRow },
            mobileAndAbove = List(10) { oneColumnRow },
        ),
    )
}
