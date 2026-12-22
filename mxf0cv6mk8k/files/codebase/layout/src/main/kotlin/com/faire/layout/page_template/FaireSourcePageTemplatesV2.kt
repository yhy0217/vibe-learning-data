package com.faire.layout.page_template

import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.FOUR_COLUMNS
import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.TWO_COLUMNS
import com.faire.layout.page_template.PageTemplates.EmptyComponent
import com.faire.layout.page_template.PageTemplates.PageTemplate.LayoutTemplate
import com.faire.layout.page_template.PageTemplates.PageTemplate.RowTemplate
import com.faire.layout.page_template.PageTemplates.RowComponent
import com.faire.proto.data.TileWrapperComponent

private val fourColumnRowWithSingleTile = RowTemplate(
    rowVariant = FOUR_COLUMNS,
    components = listOf(
        RowComponent(TileWrapperComponent),
        RowComponent(EmptyComponent),
        RowComponent(EmptyComponent),
        RowComponent(EmptyComponent),
    ),
)

private val twoColumnRowWithSingleTile = RowTemplate(
    rowVariant = TWO_COLUMNS,
    components = listOf(
        RowComponent(TileWrapperComponent),
        RowComponent(EmptyComponent),
    ),
)

internal class FaireSourcePageTemplatesV2 : TilePageTemplates() {
    override val pageSize = FaireSourceShopPageSizeResolver.EXPANDED_PAGE_SIZE

    override val defaultPage: PageTemplate<TileWrapperComponent.Companion> = createPageTemplate(
        layoutTemplate = LayoutTemplate(
            xLargeAndAbove = (1..9).map { fiveColumnRow },
            desktopAndAbove = (1..9).map { fiveColumnRow },
            tabletAndAbove = (1..11).map { fourColumnRow } + fourColumnRowWithSingleTile,
            mobileAndAbove = (1..22).map { twoColumnRow } + twoColumnRowWithSingleTile,
        ),
    )
}
