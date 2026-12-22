package com.faire.layout.page_template

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.TWO_COLUMNS
import com.faire.layout.page_template.PageTemplates.Companion.alertBannerRow
import com.faire.layout.page_template.PageTemplates.Companion.messagingBannerRow
import com.faire.layout.page_template.utils.ProductSearchPageTemplateGridEndRefinementUtils.gridEndRefinementCardsRowTemplates
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH)
internal class ProductSearchPageTemplatesTest {
    private val templates = ProductSearchPageTemplates()

    @Test
    fun `above filter header includes alert banner and messaging banner rows`() {
        val rows = ProductSearchPageTemplateUtils.getAboveFilterHeaderComponents(TWO_COLUMNS)

        assertThat(rows).contains(alertBannerRow, messagingBannerRow)
    }

    @Test
    fun `page 1 ends with the grid end refinement card rows on every viewport`() {
        val layoutTemplate = templates.getPageTemplate(1).layoutTemplate

        listOf(
            layoutTemplate.xLargeAndAbove,
            layoutTemplate.desktopAndAbove,
            layoutTemplate.tabletAndAbove,
            layoutTemplate.mobileAndAbove,
        ).forEach { rows ->
            assertThat(rows!!.takeLast(gridEndRefinementCardsRowTemplates.size))
                .isEqualTo(gridEndRefinementCardsRowTemplates)
        }
    }

    @Test
    fun `pages after the first have no grid end refinement card rows`() {
        val layoutTemplate = templates.getPageTemplate(2).layoutTemplate

        listOf(
            layoutTemplate.xLargeAndAbove,
            layoutTemplate.desktopAndAbove,
            layoutTemplate.tabletAndAbove,
            layoutTemplate.mobileAndAbove,
        ).forEach { rows ->
            assertThat(rows!!).doesNotContainAnyElementsOf(gridEndRefinementCardsRowTemplates)
        }
    }
}
