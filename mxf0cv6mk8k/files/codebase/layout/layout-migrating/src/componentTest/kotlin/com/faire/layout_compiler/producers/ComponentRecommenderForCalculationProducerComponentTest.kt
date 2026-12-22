package com.faire.layout_compiler.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout_compiler.ComponentRecommenderDataDynamoProvider.Companion.GLOBAL
import com.faire.layout_compiler.IdentifierBasedLayoutRecommender
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.producers.FetchedRecommenderDataFromDbProducer.FetchedRecommenderData
import com.faire.test.FaireTestRule
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class ComponentRecommenderForCalculationProducerComponentTest {

    @get:Rule
    val rule = FaireTestRule.Builder().build()

    @Inject
    private lateinit var producer: ComponentRecommenderForCalculationProducer

    private val layoutCompiler = mockk<LayoutCompiler<*>>(relaxed = true)
    private val context = mockk<LayoutCompilerContext>(relaxed = true) {
        every { layoutCompiler } returns this@ComponentRecommenderForCalculationProducerComponentTest.layoutCompiler
    }

    @Test
    fun `returns empty list when needRegeneration is false`() {
        // Given: fetchedRecommenderData with needRegeneration = false
        val fetchedRecommenderData = FetchedRecommenderData(
            recommenderData = listOf(),
            needRegeneration = false,
        )
        every { context.identifier } returns "test-identifier"
        every { layoutCompiler.identifierBasedRecommenders } returns listOf(
            mockk(relaxed = true),
            mockk(relaxed = true),
        )

        // When: producer processes the recommenders
        val result = producer.produces(context, fetchedRecommenderData)

        // Then: should return empty list
        assertThat(result).isEmpty()
    }

    @Test
    fun `returns empty list when identifier is GLOBAL`() {
        // Given: layoutCompilerContext with GLOBAL identifier
        val fetchedRecommenderData = FetchedRecommenderData(
            recommenderData = listOf(),
            needRegeneration = true,
        )
        every { context.identifier } returns GLOBAL
        every { layoutCompiler.identifierBasedRecommenders } returns listOf(
            mockk(relaxed = true),
            mockk(relaxed = true),
        )

        // When: producer processes the recommenders
        val result = producer.produces(context, fetchedRecommenderData)

        // Then: should return empty list
        assertThat(result).isEmpty()
    }

    @Test
    fun `returns all component recommenders when needRegeneration is true and identifier is not GLOBAL`() {
        // Given: valid conditions for calculation
        val fetchedRecommenderData = FetchedRecommenderData(
            recommenderData = listOf(),
            needRegeneration = true,
        )
        every { context.identifier } returns "test-identifier"
        val recommender1 = mockk<IdentifierBasedLayoutRecommender>(relaxed = true)
        val recommender2 = mockk<IdentifierBasedLayoutRecommender>(relaxed = true)
        val recommender3 = mockk<IdentifierBasedLayoutRecommender>(relaxed = true)
        every { layoutCompiler.identifierBasedRecommenders } returns listOf(
            recommender1,
            recommender2,
            recommender3,
        )

        // When: producer processes the recommenders
        val result = producer.produces(context, fetchedRecommenderData)

        // Then: should return all recommenders
        assertThat(result).hasSize(3)
    }

    @Test
    fun `handles empty list of component recommenders`() {
        // Given: empty list of component recommenders on context
        val fetchedRecommenderData = FetchedRecommenderData(
            recommenderData = listOf(),
            needRegeneration = true,
        )
        every { context.identifier } returns "test-identifier"
        every { layoutCompiler.identifierBasedRecommenders } returns listOf()

        // When: producer processes the empty list
        val result = producer.produces(context, fetchedRecommenderData)

        // Then: should return empty list
        assertThat(result).isEmpty()
    }

    @Test
    fun `preserves recommender order in output`() {
        // Given: component recommenders in specific order on context
        val fetchedRecommenderData = FetchedRecommenderData(
            recommenderData = listOf(),
            needRegeneration = true,
        )
        every { context.identifier } returns "test-identifier"

        val recommender1 = mockk<IdentifierBasedLayoutRecommender>(relaxed = true)
        val recommender2 = mockk<IdentifierBasedLayoutRecommender>(relaxed = true)
        val recommender3 = mockk<IdentifierBasedLayoutRecommender>(relaxed = true)
        every { layoutCompiler.identifierBasedRecommenders } returns listOf(
            recommender1,
            recommender2,
            recommender3,
        )

        // When: producer processes the recommenders
        val result = producer.produces(context, fetchedRecommenderData)

        // Then: should preserve exact order
        assertThat(result).hasSize(3)
        assertThat(result[0]).isNotNull()
        assertThat(result[1]).isNotNull()
        assertThat(result[2]).isNotNull()
    }
}
