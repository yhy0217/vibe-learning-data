package com.faire.layout.page_template

import com.faire.layout.page_template.PageTemplates.PageTemplate.LayoutTemplate
import com.faire.proto.data.TileWrapperComponent

/**
 * Desktop product category page templates when default to collapsing the sidebar.
 */
internal class DesktopCategoryPageSidebarCollapsedTemplates : TilePageTemplates() {
    // page size for taxonomy-category pages when default to collapsing the sidebar.
    override val pageSize = 60

    override val defaultPage: PageTemplate<TileWrapperComponent.Companion> = createPageTemplate(
        layoutTemplate = LayoutTemplate(
            // 10 x 6 grid
            xLargeAndAbove = (1..10).map { sixColumnRow },
            // 12 x 5 grid
            desktopAndAbove = (1..12).map { fiveColumnRow },
            // 15 x 4 grid
            tabletAndAbove = (1..15).map { fourColumnRow },
            // 30 x 2 grid
            mobileAndAbove = (1..30).map { twoColumnRow },
        ),
    )
}
