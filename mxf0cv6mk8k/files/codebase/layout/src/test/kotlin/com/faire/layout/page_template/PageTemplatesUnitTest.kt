package com.faire.layout.page_template

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.page_template.PageTemplates.PageTemplate
import com.faire.layout.page_template.PageTemplates.PageTemplate.LayoutTemplate
import com.faire.layout.page_template.PageTemplates.PageTemplate.Variant
import com.faire.proto.data.TileWrapperComponent
import org.assertj.core.api.Assertions.assertThatNoException
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class PageTemplatesUnitTest {
    @Test
    fun `only the MOBILE_APP_NON_FIRST_PAGE_EMPTY_TEMPLATE can be empty`() {
        assertThatThrownBy {
            PageTemplate(
                templateName = "test template",
                primaryPageComponentType = TileWrapperComponent,
                pageSize = 0,
                layoutTemplate = LayoutTemplate(
                    mobileAndAbove = listOf(),
                    tabletAndAbove = listOf(),
                    desktopAndAbove = listOf(),
                    xLargeAndAbove = listOf(),
                ),
            )
        }.isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("Layout template cannot be empty")

        assertThatNoException().isThrownBy {
            PageTemplate(
                templateName = "test template",
                variant = Variant.MOBILE_APP_NON_FIRST_PAGE_EMPTY_TEMPLATE,
                primaryPageComponentType = TileWrapperComponent,
                pageSize = 0,
                layoutTemplate = LayoutTemplate(
                    mobileAndAbove = listOf(),
                    tabletAndAbove = listOf(),
                    desktopAndAbove = listOf(),
                    xLargeAndAbove = listOf(),
                ),
            )
        }
    }
}
