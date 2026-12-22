package com.faire.layout_compiler

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout_compiler.layout_calculator.LayoutCalculator
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.LayoutElement.DisplayPage
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class LayoutCalculatorTest {

    private val context = mockk<LayoutCalculatorContext>(relaxed = true)

    private val calculator = LayoutCalculator(
        displayPage = DisplayPage.HOMEPAGE,
        identifierBasedRecommenders = listOf(),
        globalRecommenders = listOf(),
    )

    @Test
    fun `a recommender throwing during generate is isolated and does not drop sibling data`() {
        val goodRecommender = mockk<IdentifierBasedComponentRecommender<RecommenderData, RecommenderData>>(relaxed = true)
        every { goodRecommender.getRecommenderClassName() } returns "GoodRecommender"
        every { goodRecommender.generate(any(), any()) } returns listOf(RecommenderSeed())

        val badRecommender = mockk<IdentifierBasedComponentRecommender<RecommenderData, RecommenderData>>(relaxed = true)
        every { badRecommender.getRecommenderClassName() } returns "BadRecommender"
        every { badRecommender.generate(any(), any()) } throws RuntimeException("boom")
        every { badRecommender.getRecommenderProductArea() } returns ProductArea.RETAILER_LAYOUT_ELEMENTS

        val result = calculator.calculateRecommenderData(
            identifier = "identifier",
            recommenders = listOf(badRecommender, goodRecommender),
            context = context,
        )

        // The failing recommender contributes nothing; the surviving recommender's data still generates.
        assertThat(result).hasSize(1)
        assertThat(result.single().recommenderClassName).isEqualTo("GoodRecommender")
    }
}
