package com.faire.layout.page_template

import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.ONE_COLUMN
import com.faire.layout.page_template.PageTemplates.PageTemplate.LayoutTemplate
import com.faire.layout.page_template.PageTemplates.PageTemplate.RowTemplate
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.TileWrapperComponent

internal class FindSimilarPageTemplates : TilePageTemplates() {
    private val findSimilarHeaderComponents = listOf(
        RowTemplate(
            rowVariant = ONE_COLUMN,
            components = listOf(
                RowComponent(component = HeaderComponent),
            ),
        ),
        RowTemplate(
            rowVariant = ONE_COLUMN,
            components = listOf(
                RowComponent(component = TileWrapperComponent),
            ),
        ),
    )

    override val pageSize: Int = 60

    override val defaultPage: PageTemplate<TileWrapperComponent.Companion> = createPageTemplate(
        layoutTemplate = LayoutTemplate(
            // 10 x 6 grid
            xLargeAndAbove = buildList {
                repeat(10) { add(sixColumnRow) }
            },
            // 12 x 5 grid
            desktopAndAbove = buildList {
                repeat(12) { add(fiveColumnRow) }
            },
            // 15 x 4 grid
            tabletAndAbove = buildList {
                repeat(15) { add(fourColumnRow) }
            },
            // 30 x 2 grid
            mobileAndAbove = buildList {
                repeat(30) { add(twoColumnRow) }
            },
        ),
    )

    override val customPages: Map<Int, PageTemplate<TileWrapperComponent.Companion>>
        get() = mapOf(
            1 to createPageTemplate(
                aboveFilterLayoutTemplate = LayoutTemplate(
                    xLargeAndAbove = findSimilarHeaderComponents,
                    desktopAndAbove = findSimilarHeaderComponents,
                    tabletAndAbove = findSimilarHeaderComponents,
                    mobileAndAbove = findSimilarHeaderComponents,
                ),
                layoutTemplate = LayoutTemplate(
                    // 10 x 6 grid
                    xLargeAndAbove = buildList {
                        repeat(10) { add(sixColumnRow) }
                    },
                    // 12 x 5 grid
                    desktopAndAbove = buildList {
                        repeat(12) { add(fiveColumnRow) }
                    },
                    // 15 x 4 grid
                    tabletAndAbove = buildList {
                        repeat(15) { add(fourColumnRow) }
                    },
                    // 30 x 2 grid
                    mobileAndAbove = buildList {
                        repeat(30) { add(twoColumnRow) }
                    },
                ),
            ),
        )
}
