package com.faire.layout.layout_template

import com.faire.layout.LayoutSectionEnums
import com.faire.layout.page_template.ProductSearchPageTemplateUtils
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.mobileBrandSearchHeaderTemplate
import com.faire.layout.page_template.TilePageTemplates
import com.faire.layout.page_template.utils.ProductSearchPageTemplateGridEndRefinementUtils.gridEndRefinementCardsRowTemplates
import com.faire.proto.data.TileWrapperComponent

/**
 * Define a test page with smaller page size for testing purpose.
 */
class TestSearchPageTemplate : TilePageTemplates() {
    private val aboveFilterLayoutTemplate = PageTemplate.LayoutTemplate(
        xLargeAndAbove = ProductSearchPageTemplateUtils
            .getAboveFilterHeaderComponents(LayoutSectionEnums.TwelveColumnGridRowVariants.SIX_COLUMNS),
        desktopAndAbove = ProductSearchPageTemplateUtils
            .getAboveFilterHeaderComponents(LayoutSectionEnums.TwelveColumnGridRowVariants.FIVE_COLUMNS),
        tabletAndAbove = ProductSearchPageTemplateUtils
            .getAboveFilterHeaderComponents(LayoutSectionEnums.TwelveColumnGridRowVariants.FOUR_COLUMNS),
        mobileAndAbove = ProductSearchPageTemplateUtils
            .getAboveFilterHeaderComponents(LayoutSectionEnums.TwelveColumnGridRowVariants.TWO_COLUMNS),
    )

    override val pageSize: Int = 6

    override val defaultPage: PageTemplate<TileWrapperComponent.Companion> = createPageTemplate(
        aboveFilterLayoutTemplate = aboveFilterLayoutTemplate,
        layoutTemplate = PageTemplate.LayoutTemplate(
            // 3 x 2 grid
            xLargeAndAbove = buildList {
                repeat(3) { add(twoColumnRow) }
            },
            // 3 x 2 grid
            desktopAndAbove = buildList {
                repeat(3) { add(twoColumnRow) }
            },
            // 3 x 2 grid
            tabletAndAbove = buildList {
                repeat(3) { add(twoColumnRow) }
            },
            // 6 x 1 grid to test carousel positions
            mobileAndAbove = buildList {
                repeat(6) { add(oneColumnRow) }
            },
        ),
    )

    override val customPages: Map<Int, PageTemplate<TileWrapperComponent.Companion>>
        get() = mapOf(
            1 to createPageTemplate(
                aboveFilterLayoutTemplate = aboveFilterLayoutTemplate,
                // The reorder, incart, and irrelevance carousels are injected at dynamic positions at
                // request time, so the base page-1 template is a flat product grid (matching production).
                layoutTemplate = PageTemplate.LayoutTemplate(
                    xLargeAndAbove = buildList {
                        addAll(ProductSearchPageTemplateUtils.topPicksRows(twoColumnRow))
                        repeat(3) { add(twoColumnRow) }
                        addAll(gridEndRefinementCardsRowTemplates)
                    },
                    desktopAndAbove = buildList {
                        addAll(ProductSearchPageTemplateUtils.topPicksRows(twoColumnRow))
                        repeat(3) { add(twoColumnRow) }
                        addAll(gridEndRefinementCardsRowTemplates)
                    },
                    tabletAndAbove = buildList {
                        addAll(mobileBrandSearchHeaderTemplate)
                        addAll(ProductSearchPageTemplateUtils.topPicksRows(twoColumnRow))
                        repeat(3) { add(twoColumnRow) }
                        addAll(gridEndRefinementCardsRowTemplates)
                    },
                    mobileAndAbove = buildList {
                        addAll(mobileBrandSearchHeaderTemplate)
                        addAll(ProductSearchPageTemplateUtils.topPicksRows(oneColumnRow))
                        repeat(6) { add(oneColumnRow) }
                        addAll(gridEndRefinementCardsRowTemplates)
                    },
                ),
            ),
        )
}
