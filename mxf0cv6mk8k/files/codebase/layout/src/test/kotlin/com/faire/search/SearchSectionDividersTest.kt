package com.faire.search

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.page_template.MobileAppProductSearchPageTemplates
import com.faire.layout.page_template.PageTemplates.PageTemplate
import com.faire.layout.page_template.PageTemplates.PageTemplate.RowTemplate
import com.faire.layout.page_template.PageTemplates.RowComponent
import com.faire.layout.page_template.ProductSearchPageTemplates
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SEARCH_IRRELEVANCE_CAROUSEL_LINE_BOTTOM
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SEARCH_IRRELEVANCE_CAROUSEL_LINE_TOP
import com.faire.layout.page_template.TilePageTemplates
import com.faire.layout.page_template.utils.ProductSearchPageTemplateGridEndRefinementUtils.SEARCH_GRID_END_REFINEMENT_CARDS_LINE_BOTTOM
import com.faire.layout.page_template.utils.ProductSearchPageTemplateGridEndRefinementUtils.SEARCH_GRID_END_REFINEMENT_CARDS_LINE_TOP
import com.faire.layout.page_template.utils.ProductSearchPageTemplateIrrelevanceUtils
import com.faire.proto.data.ProductTileScreenContainer
import com.faire.proto.data.QueryProductsV2WithLeanTileResponse.OrganicRelevanceClassification
import com.faire.proto.data.WebClientSize
import com.faire.search.SearchSectionDividers.FramedSection
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

private val CAROUSEL_ROW_NAME = ProductTileScreenContainer.SEARCH_PRODUCT_RESULTS_IRRELEVANCE_PRODUCTS.name
private val MOBILE_AND_TABLET = setOf(WebClientSize.MOBILE, WebClientSize.TABLET)
private val DESKTOP_AND_XLARGE = setOf(WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP)

@TagProductArea(ProductArea.SEARCH)
internal class SearchSectionDividersTest {
    @Test
    fun `frames a section with top and bottom dividers only on its viewports`() {
        val template = templateWithCarousel(ProductSearchPageTemplates(), OrganicRelevanceClassification.HIGH)

        val framed = SearchSectionDividers.addDividerRows(
            template = template,
            viewportsBySection = mapOf(FramedSection.IRRELEVANCE_CAROUSEL to DESKTOP_AND_XLARGE),
        )

        val desktopRowNames = framed.layoutTemplate.desktopAndAbove!!.rowNames()
        val carouselIndex = desktopRowNames.indexOf(CAROUSEL_ROW_NAME)
        assertThat(desktopRowNames[carouselIndex - 1]).isEqualTo(SEARCH_IRRELEVANCE_CAROUSEL_LINE_TOP)
        assertThat(desktopRowNames[carouselIndex + 1]).isEqualTo(SEARCH_IRRELEVANCE_CAROUSEL_LINE_BOTTOM)
        assertThat(framed.layoutTemplate.mobileAndAbove).isEqualTo(template.layoutTemplate.mobileAndAbove)
        assertThat(SearchSectionDividers.dividerViewportsByName(framed.layoutTemplate)).isEqualTo(
            mapOf(
                SEARCH_IRRELEVANCE_CAROUSEL_LINE_TOP to DESKTOP_AND_XLARGE.toList(),
                SEARCH_IRRELEVANCE_CAROUSEL_LINE_BOTTOM to DESKTOP_AND_XLARGE.toList(),
            ),
        )
    }

    @Test
    fun `leaves the template untouched when no section is framed`() {
        val template = templateWithCarousel(ProductSearchPageTemplates(), OrganicRelevanceClassification.HIGH)

        assertThat(SearchSectionDividers.addDividerRows(template, mapOf())).isSameAs(template)
    }

    @ParameterizedTest
    @EnumSource(value = OrganicRelevanceClassification::class, names = ["HIGH", "MEDIUM", "LOW"])
    fun `mobile app carousel right after the grid-end section shares its divider`(
        classification: OrganicRelevanceClassification,
    ) {
        val framed = SearchSectionDividers.addDividerRows(
            template = templateWithCarousel(MobileAppProductSearchPageTemplates(), classification),
            viewportsBySection = mapOf(
                FramedSection.IRRELEVANCE_CAROUSEL to MOBILE_AND_TABLET,
                FramedSection.GRID_END_REFINEMENT_CARDS to MOBILE_AND_TABLET,
            ),
        )

        val expectedCarouselTopViewports = when (classification) {
            OrganicRelevanceClassification.LOW -> null
            else -> listOf(WebClientSize.MOBILE)
        }
        val dividerViewportsByName = SearchSectionDividers.dividerViewportsByName(framed.layoutTemplate)
        assertThat(dividerViewportsByName[SEARCH_IRRELEVANCE_CAROUSEL_LINE_TOP]).isEqualTo(expectedCarouselTopViewports)
        assertThat(dividerViewportsByName[SEARCH_IRRELEVANCE_CAROUSEL_LINE_BOTTOM]).isEqualTo(MOBILE_AND_TABLET.toList())
        assertThat(dividerViewportsByName[SEARCH_GRID_END_REFINEMENT_CARDS_LINE_TOP]).isEqualTo(MOBILE_AND_TABLET.toList())
        assertThat(dividerViewportsByName[SEARCH_GRID_END_REFINEMENT_CARDS_LINE_BOTTOM]).isEqualTo(MOBILE_AND_TABLET.toList())

        val tabletRowNames = framed.layoutTemplate.tabletAndAbove!!.rowNames()
        assertThat(tabletRowNames[tabletRowNames.indexOf(CAROUSEL_ROW_NAME) - 1])
            .isEqualTo(SEARCH_GRID_END_REFINEMENT_CARDS_LINE_BOTTOM)
        listOf(framed.layoutTemplate.mobileAndAbove!!, framed.layoutTemplate.tabletAndAbove!!).forEach { rows ->
            assertThat(rows.zipWithNext()).noneMatch { (above, below) -> above.isDivider() && below.isDivider() }
        }
    }

    private fun templateWithCarousel(
        templates: TilePageTemplates,
        classification: OrganicRelevanceClassification,
    ): PageTemplate<*> {
        return ProductSearchPageTemplateIrrelevanceUtils.getAugmentedPageTemplateWithIrrelevantCarousel(
            pageNumber = 1,
            template = templates.customPages.getValue(1),
            organicRelevanceClassification = classification,
            useTreatmentComponents = true,
        ).first
    }

    private fun List<RowTemplate>.rowNames(): List<String?> = map { it.components.first().componentNamePrefix }

    private fun RowTemplate.isDivider(): Boolean =
        components.singleOrNull()?.getType() == RowComponent.Type.DIVIDER
}
