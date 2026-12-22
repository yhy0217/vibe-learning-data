package com.faire.layout.page_template

import com.faire.layout.page_template.PageTemplates.PageTemplate.LayoutTemplate
import com.faire.proto.data.TileWrapperComponent

/**
 * Desktop product category page templates.
 */
internal class DesktopCategoryPageTemplates : TilePageTemplates() {
    // page size for taxonomy-category pages.
    override val pageSize = 40

    override val defaultPage: PageTemplate<TileWrapperComponent.Companion> = createPageTemplate(
        layoutTemplate = LayoutTemplate(
            // 8 x 5 grid
            xLargeAndAbove = (1..8).map { fiveColumnRow },
            // 10 x 4 grid
            desktopAndAbove = (1..10).map { fourColumnRow },
            tabletAndAbove = (1..10).map { fourColumnRow },
            // 20 x 2 grid
            mobileAndAbove = (1..20).map { twoColumnRow },
        ),

    )
}
