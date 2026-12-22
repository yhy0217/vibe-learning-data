package com.faire.layout.pages.cart

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.page_template.RecommenderSource
import com.faire.layout_compiler.page_template.SourceComponentMap
import com.faire.layout_compiler.page_template.TemplateSection
import com.faire.proto.data.LayoutElement
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartPageLayoutCompilerTest {
    private val compiler = CartPageLayoutCompiler()

    @Test
    fun `getPageTemplate places products you may like before recently viewed on web`() {
        assertThat(stackSourcesFor(LayoutElement.Platform.WEB)).containsExactly(
            CartPageRecommenderSource.productsYouMayLike,
            CartPageRecommenderSource.recentlyViewed,
        )
    }

    @Test
    fun `getPageTemplate places recently viewed before products you may like on app`() {
        assertThat(stackSourcesFor(LayoutElement.Platform.APP)).containsExactly(
            CartPageRecommenderSource.recentlyViewed,
            CartPageRecommenderSource.productsYouMayLike,
        )
    }

    @Test
    fun `getPageTemplate places recently viewed before products you may like without a platform`() {
        assertThat(stackSourcesFor(platform = null)).containsExactly(
            CartPageRecommenderSource.recentlyViewed,
            CartPageRecommenderSource.productsYouMayLike,
        )
    }

    private fun stackSourcesFor(platform: LayoutElement.Platform?): List<RecommenderSource.Source> {
        val context = mockk<LayoutCompilerContext>()
        every { context.platform } returns platform
        val sections = compiler.getPageTemplate(context).sectionsBuilder(SourceComponentMap.empty())
        return sections.filterIsInstance<TemplateSection.Stack>().single().componentGroups.map { it.source }
    }
}
