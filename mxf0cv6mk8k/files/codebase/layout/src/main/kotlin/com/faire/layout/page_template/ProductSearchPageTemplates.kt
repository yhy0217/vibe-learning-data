package com.faire.layout.page_template

import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.FIVE_COLUMNS
import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.FOUR_COLUMNS
import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.ONE_COLUMN
import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.SIX_COLUMNS
import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.TWO_COLUMNS
import com.faire.layout.page_template.PageTemplates.PageTemplate.LayoutTemplate
import com.faire.layout.page_template.PageTemplates.PageTemplate.RowTemplate
import com.faire.layout.page_template.PageTemplates.RowComponent
import com.faire.layout.page_template.utils.ProductSearchPageTemplateGridEndRefinementUtils.gridEndRefinementCardsRowTemplates
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.ProductTileScreenContainer
import com.faire.proto.data.TileWrapperComponent

internal class ProductSearchPageTemplates : TilePageTemplates() {
    private val aboveFilterLayoutTemplate = LayoutTemplate(
        xLargeAndAbove = ProductSearchPageTemplateUtils.getAboveFilterHeaderComponents(SIX_COLUMNS),
        desktopAndAbove = ProductSearchPageTemplateUtils.getAboveFilterHeaderComponents(FIVE_COLUMNS),
        tabletAndAbove = ProductSearchPageTemplateUtils.getAboveFilterHeaderComponents(FOUR_COLUMNS),
        mobileAndAbove = ProductSearchPageTemplateUtils.getAboveFilterHeaderComponents(TWO_COLUMNS),
    )

    override val pageSize: Int = 60

    override val defaultPage: PageTemplate<TileWrapperComponent.Companion> = createPageTemplate(
        aboveFilterLayoutTemplate = aboveFilterLayoutTemplate,
        layoutTemplate = productGrid(),
    )

    override val customPages: Map<Int, PageTemplate<TileWrapperComponent.Companion>>
        get() = mapOf(1 to firstPage)

    private val firstPage: PageTemplate<TileWrapperComponent.Companion> = createPageTemplate(
        aboveFilterLayoutTemplate = aboveFilterLayoutTemplate,
        // Carousels are injected at dynamic positions per request (see
        // ProductSearchPageTemplateIrrelevanceUtils), so the base grid is flat and sized like the
        // default page.
        layoutTemplate = productGrid(
            headerRows = mobileBrandSearchHeaderTemplate,
            trailingRows = gridEndRefinementCardsRowTemplates,
            isFirstPage = true,
        ),
    )

    private fun productGrid(
        headerRows: List<RowTemplate> = listOf(),
        trailingRows: List<RowTemplate> = listOf(),
        isFirstPage: Boolean = false,
    ): LayoutTemplate = LayoutTemplate(
        xLargeAndAbove = tileRows(nativeRow = sixColumnRow, totalRows = XLARGE_ROWS, isFirstPage = isFirstPage) +
            trailingRows,
        desktopAndAbove = tileRows(nativeRow = fiveColumnRow, totalRows = DESKTOP_ROWS, isFirstPage = isFirstPage) +
            trailingRows,
        tabletAndAbove = headerRows +
            tileRows(nativeRow = fourColumnRow, totalRows = TABLET_ROWS, isFirstPage = isFirstPage) +
            trailingRows,
        mobileAndAbove = headerRows +
            tileRows(nativeRow = twoColumnRow, totalRows = MOBILE_ROWS, isFirstPage = isFirstPage) +
            trailingRows,
    )

    private fun tileRows(
        nativeRow: RowTemplate,
        totalRows: Int,
        isFirstPage: Boolean,
    ): List<RowTemplate> = buildList {
        if (isFirstPage) {
            addAll(ProductSearchPageTemplateUtils.topPicksRows(nativeRow))
        }
        repeat(totalRows) { add(nativeRow) }
    }

    companion object {
        private const val XLARGE_ROWS = 10
        private const val DESKTOP_ROWS = 12
        private const val TABLET_ROWS = 15
        private const val MOBILE_ROWS = 30

        // All prefixes should be unique and should not overlap with other values, to avoid partial matches.
        const val SEARCH_BRAND_COMPONENT_GENERAL_PREFIX = "search_brand_component_general"
        const val SEARCH_PRODUCT_COMPONENT_MOBILE_PREFIX = "search_brand_component_mobile"
        const val SEARCH_PRODUCT_COMPONENT_TABLET_ABOVE_PREFIX = "search_brand_component_tablet_above"
        const val SEARCH_PRODUCT_RESULTS_SUGGESTED_BRAND_PRODUCTS = "SEARCH_PRODUCT_RESULTS_SUGGESTED_BRAND_PRODUCTS"
        const val SEARCH_PRODUCT_BRAND_QUERY_HEADER_COMPONENT = "SEARCH_PRODUCT_BRAND_QUERY_HEADER_COMPONENT"

        const val SPELLCHECK_HEADER_COMPONENT = "SPELLCHECK_HEADER_COMPONENT"
        const val SPELLCHECK_SUBHEADER_COMPONENT = "SPELLCHECK_SUBHEADER_COMPONENT"

        const val CATEGORY_RECOMMENDATION_LINK_HEADER_COMPONENT = "CATEGORY_RECOMMENDATION_LINK_HEADER_COMPONENT"

        const val BRANDS_OFF_FAIRE_HEADER_COMPONENT = "BRANDS_OFF_FAIRE_HEADER_COMPONENT"

        const val MOBILE_BRAND_SEARCH_HEADER_COMPONENT = "BRAND_SEARCH_HEADER_COMPONENT"

        const val VALUE_PROP_GLOBAL_SEARCH_ALERT_BANNER_COMPONENT = "VALUE_PROP_GLOBAL_SEARCH_ALERT_BANNER_COMPONENT"
        const val VALUE_PROP_GLOBAL_SEARCH_MESSAGING_BANNER_COMPONENT =
            "VALUE_PROP_GLOBAL_SEARCH_MESSAGING_BANNER_COMPONENT"

        const val SEARCH_PRODUCT_IRRELEVANT_RESULTS_HEADER_COMPONENT = "irrelevance_differentiation_results_header"

        const val MISSION_SEARCH_HEADER_COMPONENT = "MISSION_SEARCH_HEADER_COMPONENT"

        const val SEARCH_IRRELEVANCE_CAROUSEL_LINE_TOP = "search_horizontal_line_top_relevance_carousel_web"
        const val SEARCH_IRRELEVANCE_CAROUSEL_LINE_BOTTOM = "search_horizontal_line_bottom_relevance_carousel_web"

        const val TOP_PICKS_TILE_COUNT = 12
        const val TOP_PICKS_HEADER_COMPONENT = "search_top_picks_header"
        const val TOP_PICKS_ALL_RESULTS_HEADER_COMPONENT = "search_top_picks_all_results_header"
        val TOP_PICKS_TILE_COMPONENT_NAME = ProductTileScreenContainer.SEARCH_PRODUCT_RESULTS_TOP_PICKS_PRODUCTS.name

        val mobileBrandSearchHeaderTemplate = listOf(
            RowTemplate(
                rowVariant = ONE_COLUMN,
                components = listOf(
                    RowComponent(
                        component = HeaderComponent,
                        componentNamePrefix = MOBILE_BRAND_SEARCH_HEADER_COMPONENT,
                    ),
                ),
            ),
        )
    }
}
