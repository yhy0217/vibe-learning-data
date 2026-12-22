package com.faire.layout.page_template

import com.faire.layout.page_template.PageTemplates.PageTemplate.LayoutTemplate
import com.faire.proto.data.TileWrapperComponent

/**
 * Faire Source page template.
 * Caps the grid at four columns to leave room for the Faire Source side cart.
 */
internal class FaireSourcePageTemplates : TilePageTemplates() {
    // page size for Faire Source pages.
    override val pageSize = FaireSourceShopPageSizeResolver.CONTROL_PAGE_SIZE

    override val defaultPage: PageTemplate<TileWrapperComponent.Companion> = createPageTemplate(
        layoutTemplate = LayoutTemplate(
            // 9 x 4 grid
            xLargeAndAbove = (1..9).map { fourColumnRow },
            // 9 x 4 grid
            desktopAndAbove = (1..9).map { fourColumnRow },
            // 9 x 4 grid
            tabletAndAbove = (1..9).map { fourColumnRow },
            // 18 x 2 grid
            mobileAndAbove = (1..18).map { twoColumnRow },
        ),
    )
}
