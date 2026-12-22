package com.faire.layout.page_template

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.layout_template.TestSearchPageTemplate
import com.faire.layout.page_template.PageTemplates.PageTemplate.LayoutTemplate
import com.faire.layout.page_template.PageTemplates.PageTemplate.RowTemplate
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.mobileBrandSearchHeaderTemplate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class SearchPageTemplateUnitTest {
    val realTemplate = ProductSearchPageTemplates()

    val testTemplate = TestSearchPageTemplate()

    @Test
    fun `real template content`() {
        assertThat(realTemplate.pageSize).isEqualTo(60)
        assertThat(realTemplate.customPages.keys).containsExactly(1)
        with(realTemplate.customPages.getValue(1)) {
            assertThat(layoutTemplate.tabletAndAbove).containsAll(mobileBrandSearchHeaderTemplate)
            assertThat(layoutTemplate.mobileAndAbove).containsAll(mobileBrandSearchHeaderTemplate)
        }
        assertThat(realTemplate.customPages.values).noneSatisfy {
            assertThat(it.layoutTemplate).isEqualTo(realTemplate.defaultPage.layoutTemplate)
        }
    }

    @Test
    fun `test template content`() {
        assertThat(testTemplate.pageSize).isEqualTo(6)

        // assert that the test template is the same as the real template
        assertThat(testTemplate.defaultPage.aboveFilterLayoutTemplate)
            .isEqualTo(realTemplate.defaultPage.aboveFilterLayoutTemplate)
        assertLayoutTemplateEquality(realTemplate.defaultPage.layoutTemplate, testTemplate.defaultPage.layoutTemplate)

        for ((page, pageTemplate) in testTemplate.customPages) {
            val realCustomPage = realTemplate.customPages[page]
            assertThat(realCustomPage?.aboveFilterLayoutTemplate).isEqualTo(pageTemplate.aboveFilterLayoutTemplate)
            assertLayoutTemplateEquality(realCustomPage?.layoutTemplate, pageTemplate.layoutTemplate)
        }
    }

    private fun assertLayoutTemplateEquality(a: LayoutTemplate?, b: LayoutTemplate?) {
        assertDistinctComponents(a?.xLargeAndAbove, b?.xLargeAndAbove)
        assertDistinctComponents(a?.desktopAndAbove, b?.desktopAndAbove)
        assertDistinctComponents(a?.tabletAndAbove, b?.tabletAndAbove)
        assertDistinctComponents(a?.mobileAndAbove, b?.mobileAndAbove)
    }

    private fun assertDistinctComponents(a: List<RowTemplate>?, b: List<RowTemplate>?) {
        val aTypes = a?.flatMap { it.components }?.distinct()
        val bTypes = b?.flatMap { it.components }?.distinct()
        assertThat(aTypes).isEqualTo(bTypes)
    }
}
