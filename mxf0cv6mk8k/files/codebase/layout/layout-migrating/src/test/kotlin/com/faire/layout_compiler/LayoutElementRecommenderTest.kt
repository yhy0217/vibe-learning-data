package com.faire.layout_compiler

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Type.IN_PAGE_IMAGE
import com.faire.proto.data.LayoutElement.Type.LARGE_PRODUCT_GRID
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SDUI)
internal class LayoutElementRecommenderTest {

    @Test
    fun `generate produces same output as recommend wrapped in LayoutElementRecommenderData`() {
        val recommender = TestLayoutElementRecommender()
        val context = UnimplementedLayoutCalculatorContext()
        val identifier = "test_identifier"

        val recommendOutput = recommender.recommend(context, identifier)
        val generateOutput = recommender.generate(context, identifier)

        assertThat(generateOutput).hasSize(recommendOutput.size)
        for (index in recommendOutput.indices) {
            assertGeneratedMatchesRecommended(
                generated = generateOutput!![index],
                recommended = recommendOutput[index],
                context = context,
                identifier = identifier,
            )
        }
    }

    @Test
    fun `generate produces same output as recommend when multiple elements returned`() {
        val element1 = LayoutElement(type = IN_PAGE_IMAGE, mainText = "First")
        val element2 = LayoutElement(type = LARGE_PRODUCT_GRID, mainText = "Second")
        val element3 = LayoutElement(type = IN_PAGE_IMAGE, mainText = "Third")
        val recommender = TestLayoutElementRecommender(elementsToRecommend = listOf(element1, element2, element3))
        val context = UnimplementedLayoutCalculatorContext()
        val identifier = "test"

        val recommendOutput = recommender.recommend(context, identifier)
        val generateOutput = recommender.generate(context, identifier)

        assertThat(recommendOutput).containsExactly(element1, element2, element3)
        assertThat(generateOutput).hasSize(3)
        assertGeneratedMatchesRecommended(generateOutput!![0], element1, context, identifier)
        assertGeneratedMatchesRecommended(generateOutput[1], element2, context, identifier)
        assertGeneratedMatchesRecommended(generateOutput[2], element3, context, identifier)
    }

    @Test
    fun `generate produces same output as recommend when empty list returned`() {
        val recommender = TestLayoutElementRecommender(elementsToRecommend = listOf())
        val context = UnimplementedLayoutCalculatorContext()
        val identifier = "test"

        val recommendOutput = recommender.recommend(context, identifier)
        val generateOutput = recommender.generate(context, identifier)

        assertThat(recommendOutput).isEmpty()
        assertThat(generateOutput).isEmpty()
    }

    @Test
    fun `update produces same output as updateOrRemoveElement wrapped in LayoutElementRecommenderData`() {
        val inputLayoutElement = LayoutElement(type = IN_PAGE_IMAGE, mainText = "Original")
        val recommender = TestLayoutElementRecommender()
        val context = UnimplementedLayoutCompilerContext()
        val data = LayoutElementRecommenderData(
            layoutElement = inputLayoutElement,
            layoutElementIdentifier = "test_id",
            layoutElementRecommenderClassName = "test",
        )

        val updateOrRemoveOutput = recommender.updateOrRemoveElement(context, inputLayoutElement)
        val updateOutput = recommender.update(context, data)

        assertThat(updateOutput).isNotNull()
        assertThat(updateOutput!!.layoutElement).isSameAs(updateOrRemoveOutput)
    }

    @Test
    fun `update produces same null output as updateOrRemoveElement when element filtered`() {
        val inputLayoutElement = LayoutElement(type = IN_PAGE_IMAGE)
        val recommender = TestLayoutElementRecommender(elementToReturn = null)
        val context = UnimplementedLayoutCompilerContext()
        val data = LayoutElementRecommenderData(
            layoutElement = inputLayoutElement,
            layoutElementIdentifier = "test_id",
            layoutElementRecommenderClassName = "test",
        )

        val updateOrRemoveOutput = recommender.updateOrRemoveElement(context, inputLayoutElement)
        val updateOutput = recommender.update(context, data)

        assertThat(updateOrRemoveOutput).isNull()
        assertThat(updateOutput).isNull()
    }

    @Test
    fun `update produces same output as updateOrRemoveElement with complex element`() {
        val inputLayoutElement = LayoutElement(
            type = IN_PAGE_IMAGE,
            mainText = "Click Me",
            tokens = listOf("p_123", "p_456"),
            onClickEventName = "test_event",
        )
        val updatedLayoutElement = LayoutElement(
            type = LARGE_PRODUCT_GRID,
            mainText = "Updated Grid",
            tokens = listOf("p_789"),
            ctaText = "Shop All",
        )
        val recommender = TestLayoutElementRecommender(elementToReturn = updatedLayoutElement)
        val context = UnimplementedLayoutCompilerContext()
        val data = LayoutElementRecommenderData(
            layoutElement = inputLayoutElement,
            layoutElementIdentifier = "test_id",
            layoutElementRecommenderClassName = "test",
        )

        val updateOrRemoveOutput = recommender.updateOrRemoveElement(context, inputLayoutElement)
        val updateOutput = recommender.update(context, data)

        assertThat(updateOrRemoveOutput).isSameAs(updatedLayoutElement)
        assertThat(updateOutput).isNotNull()
        assertThat(updateOutput!!.layoutElement).isSameAs(updateOrRemoveOutput)
        assertThat(updateOutput.layoutElement).isSameAs(updatedLayoutElement)
    }

    /**
     * Helper function to verify that a generated LayoutElementRecommenderDataInterface matches the expected
     * recommended layout element with properly populated metadata fields.
     */
    private fun assertGeneratedMatchesRecommended(
        generated: LayoutElementRecommenderDataInterface,
        recommended: LayoutElement,
        context: LayoutCalculatorContext,
        identifier: String,
    ) {
        // Verify that the generated element has the same base content as recommended
        assertThat(generated.layoutElement.type).isEqualTo(recommended.type)
        assertThat(generated.layoutElement.mainText).isEqualTo(recommended.mainText)
        assertThat(generated.layoutElement.tokens).isEqualTo(recommended.tokens)
        assertThat(generated.layoutElement.onClickEventName).isEqualTo(recommended.onClickEventName)

        // Verify that metadata fields are populated correctly
        assertThat(generated.layoutElement.displayPage).isEqualTo(context.displayPage)
        assertThat(generated.layoutElement.identifier).isEqualTo(identifier)
    }

    /**
     * Test implementation of LayoutElementRecommender for testing passthrough behavior.
     */
    private class TestLayoutElementRecommender(
        private val elementsToRecommend: List<LayoutElement> = listOf(
            LayoutElement(type = IN_PAGE_IMAGE, mainText = "Default"),
        ),
        private val elementToReturn: LayoutElement? = LayoutElement(type = IN_PAGE_IMAGE, mainText = "Default Updated"),
    ) : LayoutElementRecommender() {

        override fun recommend(context: LayoutCalculatorContext, identifier: String?): List<LayoutElement> {
            return elementsToRecommend
        }

        override fun updateOrRemoveElement(context: LayoutCompilerContext, layoutElement: LayoutElement): LayoutElement? {
            return elementToReturn
        }
    }
}
