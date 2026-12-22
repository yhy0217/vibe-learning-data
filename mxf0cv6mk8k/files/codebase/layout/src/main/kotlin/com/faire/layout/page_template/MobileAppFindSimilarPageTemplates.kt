package com.faire.layout.page_template

import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.ONE_COLUMN
import com.faire.layout.page_template.PageTemplates.PageTemplate.LayoutTemplate
import com.faire.layout.page_template.PageTemplates.PageTemplate.RowTemplate
import com.faire.proto.data.TileWrapperComponent

internal class MobileAppFindSimilarPageTemplates : TilePageTemplates() {
    private val findSimilarHeaderComponent = RowTemplate(
        rowVariant = ONE_COLUMN,
        components = listOf(
            RowComponent(component = TileWrapperComponent),
        ),
    )

    override val pageSize: Int = 10

    override val defaultPage: PageTemplate<TileWrapperComponent.Companion> = createPageTemplate(
        layoutTemplate = LayoutTemplate(
            xLargeAndAbove = null,
            desktopAndAbove = null,
            tabletAndAbove = buildList {
                repeat(2) { add(fiveColumnRow) }
            },
            mobileAndAbove = buildList {
                repeat(5) { add(twoColumnRow) }
            },
        ),
    )

    override val customPages: Map<Int, PageTemplate<TileWrapperComponent.Companion>>
        get() = mapOf(
            1 to createPageTemplate(
                primaryPageComponentType = TileWrapperComponent,
                pageSize = pageSize,
                aboveFilterLayoutTemplate = LayoutTemplate(
                    xLargeAndAbove = listOf(findSimilarHeaderComponent),
                    desktopAndAbove = listOf(findSimilarHeaderComponent),
                    tabletAndAbove = listOf(findSimilarHeaderComponent),
                    mobileAndAbove = listOf(findSimilarHeaderComponent),
                ),
                layoutTemplate = LayoutTemplate(
                    xLargeAndAbove = null,
                    desktopAndAbove = null,
                    tabletAndAbove = buildList {
                        repeat(2) { add(fiveColumnRow) }
                    },
                    mobileAndAbove = buildList {
                        repeat(5) { add(twoColumnRow) }
                    },
                ),
            ),
        )
}
