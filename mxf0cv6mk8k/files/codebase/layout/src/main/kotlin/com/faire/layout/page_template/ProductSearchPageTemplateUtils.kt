package com.faire.layout.page_template

import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants
import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.FIVE_COLUMNS
import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.FOUR_COLUMNS
import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.ONE_COLUMN
import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.SIX_COLUMNS
import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.TWO_COLUMNS
import com.faire.layout.page_template.PageTemplates.Companion.alertBannerRow
import com.faire.layout.page_template.PageTemplates.Companion.assignmentRecordingSpacer
import com.faire.layout.page_template.PageTemplates.Companion.fiveColumnRow
import com.faire.layout.page_template.PageTemplates.Companion.fourColumnRow
import com.faire.layout.page_template.PageTemplates.Companion.messagingBannerRow
import com.faire.layout.page_template.PageTemplates.Companion.sixColumnRow
import com.faire.layout.page_template.PageTemplates.Companion.twoColumnRow
import com.faire.layout.page_template.PageTemplates.PageTemplate
import com.faire.layout.page_template.PageTemplates.PageTemplate.RowTemplate
import com.faire.layout.page_template.PageTemplates.RowComponent
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.BRANDS_OFF_FAIRE_HEADER_COMPONENT
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.CATEGORY_RECOMMENDATION_LINK_HEADER_COMPONENT
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.MISSION_SEARCH_HEADER_COMPONENT
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.MOBILE_BRAND_SEARCH_HEADER_COMPONENT
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SEARCH_BRAND_COMPONENT_GENERAL_PREFIX
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SEARCH_PRODUCT_BRAND_QUERY_HEADER_COMPONENT
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SEARCH_PRODUCT_COMPONENT_MOBILE_PREFIX
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SEARCH_PRODUCT_COMPONENT_TABLET_ABOVE_PREFIX
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SEARCH_PRODUCT_RESULTS_SUGGESTED_BRAND_PRODUCTS
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SPELLCHECK_HEADER_COMPONENT
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SPELLCHECK_SUBHEADER_COMPONENT
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.TOP_PICKS_ALL_RESULTS_HEADER_COMPONENT
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.TOP_PICKS_HEADER_COMPONENT
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.TOP_PICKS_TILE_COMPONENT_NAME
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.TOP_PICKS_TILE_COUNT
import com.faire.proto.data.BrandInformationComponent
import com.faire.proto.data.ButtonComponent
import com.faire.proto.data.DividerComponent
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.TileWrapperComponent
import com.faire.proto.data.WebClientSize

internal object ProductSearchPageTemplateUtils {
    fun getAboveFilterHeaderComponents(
        rowVariant: TwelveColumnGridRowVariants,
    ): List<RowTemplate> {
        return getBrandSearchRowTemplates(rowVariant) +
            getBrandsOffFaireRowTemplates() +
            getSpellcheckRowTemplates() +
            getCategoryRecommendationRowTemplates() +
            getMissionSearchHeaderRowTemplates() +
            listOf(assignmentRecordingSpacer, alertBannerRow, messagingBannerRow)
    }

    private fun getBrandsOffFaireRowTemplates(): List<RowTemplate> {
        return listOf(
            RowTemplate(
                rowVariant = ONE_COLUMN,
                components = listOf(
                    RowComponent(
                        component = HeaderComponent,
                        componentNamePrefix = BRANDS_OFF_FAIRE_HEADER_COMPONENT,
                    ),
                ),
            ),
        )
    }

    private fun getMissionSearchHeaderRowTemplates(): List<RowTemplate> {
        return listOf(
            RowTemplate(
                rowVariant = ONE_COLUMN,
                components = listOf(
                    RowComponent(
                        component = HeaderComponent,
                        componentNamePrefix = MISSION_SEARCH_HEADER_COMPONENT,
                    ),
                ),
            ),
        )
    }

    private fun getCategoryRecommendationRowTemplates(): List<RowTemplate> {
        return listOf(
            RowTemplate(
                rowVariant = ONE_COLUMN,
                components = listOf(
                    RowComponent(
                        component = HeaderComponent,
                        componentNamePrefix = CATEGORY_RECOMMENDATION_LINK_HEADER_COMPONENT,
                    ),
                ),
            ),
        )
    }

    private fun getSpellcheckRowTemplates(): List<RowTemplate> {
        return listOf(
            RowTemplate(
                rowVariant = ONE_COLUMN,
                components = listOf(
                    RowComponent(component = HeaderComponent, componentNamePrefix = SPELLCHECK_HEADER_COMPONENT),
                ),
            ),
            RowTemplate(
                rowVariant = ONE_COLUMN,
                components = listOf(
                    RowComponent(component = HeaderComponent, componentNamePrefix = SPELLCHECK_SUBHEADER_COMPONENT),
                ),
            ),
        )
    }

    // All brands search components from [LayoutSDUISearchPageFetcher.getBrandSearchComponents]
    private fun getBrandSearchRowTemplates(
        rowVariant: TwelveColumnGridRowVariants,
    ): List<RowTemplate> {
        val tileComponents = getBrandSearchTileRowTemplates(rowVariant)
        return listOf(
            // iOS emergent override: HeaderComponent with SEARCH_PRODUCT_BRAND_QUERY_HEADER_COMPONENT
            // from [SearchPageSDUIBrandHeaderHelpers.buildBrandHeaderComponentOverride]
            RowTemplate(
                rowVariant = ONE_COLUMN,
                components = listOf(
                    RowComponent(
                        component = HeaderComponent,
                        componentNamePrefix = SEARCH_PRODUCT_BRAND_QUERY_HEADER_COMPONENT,
                    ),
                ),
            ),
            // The new brandInformationComponent from [SearchPageSDUIComponentHelpers.buildBrandHeader]
            // this will replace the following 2 components
            RowTemplate(
                rowVariant = ONE_COLUMN,
                components = listOf(
                    RowComponent(
                        component = BrandInformationComponent,
                        componentNamePrefix = SEARCH_PRODUCT_BRAND_QUERY_HEADER_COMPONENT,
                    ),
                ),
            ),
            // Mobile header from [SearchPageSDUIComponentHelpers.buildBrandHeader]
            RowTemplate(
                rowVariant = ONE_COLUMN,
                components = listOf(
                    RowComponent(component = HeaderComponent, componentNamePrefix = SEARCH_PRODUCT_COMPONENT_MOBILE_PREFIX),
                ),
            ),
            // Tablet and above header from [SearchPageSDUIComponentHelpers.buildBrandHeader]
            RowTemplate(
                rowVariant = ONE_COLUMN,
                components = listOf(
                    RowComponent(
                        component = HeaderComponent,
                        componentNamePrefix = SEARCH_PRODUCT_COMPONENT_TABLET_ABOVE_PREFIX,
                    ),
                ),
            ),
            // Brand Search Related Header (inserted before tile components)
            RowTemplate(
                rowVariant = ONE_COLUMN,
                components = listOf(
                    RowComponent(
                        component = HeaderComponent,
                        componentNamePrefix = MOBILE_BRAND_SEARCH_HEADER_COMPONENT,
                    ),
                ),
            ),
        ) +
            // brand search tiles
            // [searchPageSDUIComponentHelpers.buildPerViewportTiles]
            tileComponents +
            listOf(
                // Mobile show all button
                // [searchPageSDUIComponentHelpers.buildMobileShowAllButton]
                RowTemplate(
                    rowVariant = ONE_COLUMN,
                    components = listOf(
                        RowComponent(
                            component = ButtonComponent,
                            componentNamePrefix = SEARCH_PRODUCT_COMPONENT_MOBILE_PREFIX,
                        ),
                    ),
                ),
                // tablet and above divider
                // [searchPageSDUIComponentHelpers.buildBrandSearchDividerComponent]
                RowTemplate(
                    rowVariant = ONE_COLUMN,
                    components = listOf(
                        RowComponent(
                            component = DividerComponent,
                            componentNamePrefix = SEARCH_PRODUCT_COMPONENT_TABLET_ABOVE_PREFIX,
                        ),
                    ),
                ),
                // More results header
                // [searchPageSDUIComponentHelpers.buildMoreResultsHeaderComponent]
                RowTemplate(
                    rowVariant = ONE_COLUMN,
                    components = listOf(
                        RowComponent(
                            component = HeaderComponent,
                            componentNamePrefix = SEARCH_BRAND_COMPONENT_GENERAL_PREFIX,
                        ),
                    ),
                ),
            )
    }

    @Suppress("ElseCaseInsteadOfExhaustiveWhen")
    private fun getBrandSearchTileRowTemplates(
        rowVariant: TwelveColumnGridRowVariants,
    ): List<RowTemplate> {
        val rows = when (rowVariant) {
            TWO_COLUMNS -> {
                List(4) { twoColumnRow }
            }
            FOUR_COLUMNS -> {
                List(2) { fourColumnRow }
            }
            FIVE_COLUMNS -> {
                List(2) { fiveColumnRow }
            }
            SIX_COLUMNS -> {
                List(2) { sixColumnRow }
            }
            else -> throw IllegalArgumentException("Unsupported row variant: $rowVariant")
        }
        return rows.map { row ->
            row.copy(
                components = row.components.map { component ->
                    component.copy(
                        componentNamePrefix = SEARCH_PRODUCT_RESULTS_SUGGESTED_BRAND_PRODUCTS,
                    )
                },
            )
        }
    }

    fun topPicksRows(rowLayout: RowTemplate): List<RowTemplate> {
        val columns = rowLayout.components.size
        val tileRow = RowTemplate(
            rowVariant = rowLayout.rowVariant,
            components = List(columns) {
                RowComponent(
                    component = TileWrapperComponent,
                    componentNamePrefix = TOP_PICKS_TILE_COMPONENT_NAME,
                    isPrimary = false,
                )
            },
        )
        val tileRowCount = (TOP_PICKS_TILE_COUNT + columns - 1) / columns
        return listOf(headerRow(TOP_PICKS_HEADER_COMPONENT)) +
            List(tileRowCount) { tileRow } +
            headerRow(TOP_PICKS_ALL_RESULTS_HEADER_COMPONENT)
    }

    fun augmentTemplate(
        template: PageTemplate<*>,
        transforms: List<(List<RowTemplate>?, WebClientSize) -> List<RowTemplate>?>,
    ): PageTemplate<*> {
        return template.copy(
            aboveFilterLayoutTemplate = template.aboveFilterLayoutTemplate,
            layoutTemplate = template.layoutTemplate.copy(
                xLargeAndAbove = transforms.fold(template.layoutTemplate.xLargeAndAbove) { rows, transform ->
                    transform(rows, WebClientSize.XLARGE_DESKTOP)
                },
                desktopAndAbove = transforms.fold(template.layoutTemplate.desktopAndAbove) { rows, transform ->
                    transform(rows, WebClientSize.DESKTOP)
                },
                tabletAndAbove = transforms.fold(template.layoutTemplate.tabletAndAbove) { rows, transform ->
                    transform(rows, WebClientSize.TABLET)
                },
                mobileAndAbove = transforms.fold(template.layoutTemplate.mobileAndAbove) { rows, transform ->
                    transform(rows, WebClientSize.MOBILE)
                },
            ),
        )
    }

    private fun headerRow(componentName: String): RowTemplate {
        return RowTemplate(
            rowVariant = ONE_COLUMN,
            components = listOf(RowComponent(component = HeaderComponent, componentNamePrefix = componentName)),
        )
    }
}
