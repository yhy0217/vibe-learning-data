package com.faire.layout.product_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.LayoutElement
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageLayoutElementRecommenderTest {
    @Test
    fun `pdp elements default to having a one tile minimum`() {
        val recommender = TestProductPageLayoutElementRecommender()

        assertThat(recommender.getMinTileOverride()).isEqualTo(1)
    }

    @Test
    fun `recommenders can override the tile minimum`() {
        val recommender = TestProductPageLayoutElementRecommender(
            minTiles = 3,
        )

        assertThat(recommender.getMinTileOverride()).isEqualTo(3)
    }

    @Test
    fun `recommend uses the unpopulated element`() {
        val recommender = TestProductPageLayoutElementRecommender()

        assertThat(recommender.recommend(mockk<LayoutCalculatorContext>()).single().onClickEventName)
            .isEqualTo("test")
    }

    @Test
    fun `update or remove catches internal errors`() {
        val recommender = TestProductPageLayoutElementRecommender()
        val initialElement = recommender.recommend(mockk<LayoutCalculatorContext>()).single()

        assertThat(recommender.updateOrRemoveElement(UnimplementedLayoutCompilerContext(), initialElement))
            .isEqualTo(initialElement)

        recommender.throwOnNextUpdate()
        assertThat(recommender.updateOrRemoveElement(UnimplementedLayoutCompilerContext(), initialElement))
            .isNull()
    }

    private class TestProductPageLayoutElementRecommender(
        val minTiles: Int? = null,
    ) : ProductPageLayoutElementRecommender() {
        private var throwOnNextUpdate = false

        override val config = RecommenderConfig(shuffleTokens = true, minTileOverride = minTiles ?: super.config.minTileOverride)

        fun throwOnNextUpdate() {
            throwOnNextUpdate = true
        }

        override fun getUnpopulatedElement(): LayoutElement? {
            return LayoutElement(onClickEventName = "test")
        }

        override fun updateOrRemoveElementUnsafe(
            context: LayoutCompilerContext,
            layoutElement: LayoutElement,
        ): LayoutElement? {
            if (throwOnNextUpdate) {
                throwOnNextUpdate = false
                throw IllegalStateException("Unexpected failure")
            }

            return layoutElement
        }
    }
}
