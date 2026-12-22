package com.faire.layout.page_template

import com.faire.proto.data.TileWrapperComponent

/**
 * Reorder Hub page templates.
 *
 * Uses the same formatting as [ProductSearchPageTemplates] but without the custom
 * formatting for BI search and components above the filter bar.
 */
internal class ReorderHubPageTemplates : TilePageTemplates() {
    override val pageSize = 60

    override val defaultPage: PageTemplate<TileWrapperComponent.Companion> = createPageTemplate(
        layoutTemplate = PageTemplate.LayoutTemplate(
            xLargeAndAbove = List(10) { sixColumnRow },
            desktopAndAbove = List(12) { fiveColumnRow },
            tabletAndAbove = List(15) { fourColumnRow },
            mobileAndAbove = List(30) { twoColumnRow },
        ),
    )
}
