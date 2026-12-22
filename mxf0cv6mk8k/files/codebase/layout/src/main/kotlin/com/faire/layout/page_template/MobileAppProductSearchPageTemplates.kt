package com.faire.layout.page_template

import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.FIVE_COLUMNS
import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.TWO_COLUMNS
import com.faire.layout.page_template.PageTemplates.PageTemplate.LayoutTemplate
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.mobileBrandSearchHeaderTemplate
import com.faire.layout.page_template.utils.ProductSearchPageTemplateGridEndRefinementUtils.gridEndRefinementCardsRowTemplates
import com.faire.proto.data.TileWrapperComponent

/**
 * Mobile app product search page templates.
 * Only mobileAndAbove and tabletAndAbove is set to support mobile app.
 */
internal class MobileAppProductSearchPageTemplates : MobileAppTemplates() {
    private val aboveFilterLayoutTemplate = LayoutTemplate(
        mobileAndAbove = ProductSearchPageTemplateUtils.getAboveFilterHeaderComponents(TWO_COLUMNS),
        tabletAndAbove = ProductSearchPageTemplateUtils.getAboveFilterHeaderComponents(FIVE_COLUMNS),
        desktopAndAbove = null,
        xLargeAndAbove = null,
    )

    override val pageSize: Int = 10

    override val defaultPage: PageTemplate<TileWrapperComponent.Companion> = createPageTemplate(
        aboveFilterLayoutTemplate = aboveFilterLayoutTemplate,
        layoutTemplate = LayoutTemplate(
            mobileAndAbove = buildList {
                repeat(5) { add(twoColumnRow) }
            },
            tabletAndAbove = buildList {
                repeat(2) { add(fiveColumnRow) }
            },
            desktopAndAbove = null,
            xLargeAndAbove = null,
        ),
    )

    override val customPages: Map<Int, PageTemplate<TileWrapperComponent.Companion>>
        // Mobile app pages are infinite scrolling,
        get() = mapOf(
            1 to createPageTemplate(
                aboveFilterLayoutTemplate = aboveFilterLayoutTemplate,
                layoutTemplate = LayoutTemplate(
                    xLargeAndAbove = null,
                    desktopAndAbove = null,
                    tabletAndAbove = buildList {
                        addAll(mobileBrandSearchHeaderTemplate)
                        addAll(ProductSearchPageTemplateUtils.topPicksRows(fiveColumnRow))
                        repeat(2) { add(fiveColumnRow) }
                        addAll(gridEndRefinementCardsRowTemplates)
                    },
                    mobileAndAbove = buildList {
                        addAll(mobileBrandSearchHeaderTemplate)
                        addAll(ProductSearchPageTemplateUtils.topPicksRows(twoColumnRow))
                        repeat(5) { add(twoColumnRow) }
                        addAll(gridEndRefinementCardsRowTemplates)
                    },
                ),
            ),
        )
}
