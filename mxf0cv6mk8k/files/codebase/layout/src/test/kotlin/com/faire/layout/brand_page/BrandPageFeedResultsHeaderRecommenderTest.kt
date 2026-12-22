package com.faire.layout.brand_page

import com.faire.api.isInstanceOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.proto.data.Component
import com.faire.proto.data.HeaderComponent
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageFeedResultsHeaderRecommenderTest {
    private val recommender = BrandPageFeedResultsHeaderRecommender()

    @Test
    fun `produces the graph-produced results header`() {
        val header = Component(headerComponent = HeaderComponent())

        val data = recommender.produces(context(), Result.success(header))

        assertThat(data).isInstanceOf<BrandPageFeedComponentData>()
        assertThat(recommender.convert(context(), data as BrandPageFeedComponentData, mockk<TileBatch>(relaxed = true)))
            .containsExactly(header)
    }

    @Test
    fun `produces nothing when the graph produced no results header`() {
        assertThat(recommender.produces(context(), Result.success(null))).isNull()
    }

    @Test
    fun `drops only the results header when producing it failed`() {
        assertThat(recommender.produces(context(), Result.failure(IllegalStateException("boom")))).isNull()
    }

    private fun context(): LayoutCompilerContext {
        val context = mockk<LayoutCompilerContext>(relaxed = true)
        every { context.layoutCompiler } returns null
        return context
    }
}
