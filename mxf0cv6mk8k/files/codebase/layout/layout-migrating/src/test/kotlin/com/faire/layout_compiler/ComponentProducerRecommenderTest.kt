package com.faire.layout_compiler

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.proto.data.Component
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class ComponentProducerRecommenderTest {

    private val context = UnimplementedLayoutCompilerContext()
    private val calculatorContext = UnimplementedLayoutCalculatorContext()

    @Test
    fun `generate always returns null since producer recommenders are online-only`() {
        val recommender = TestProducerRecommender()

        assertThat(recommender.generate(context = calculatorContext, identifier = "id")).isNull()
    }

    @Test
    fun `update throws since it is unused for producer recommenders`() {
        val recommender = TestProducerRecommender()

        assertThatThrownBy { recommender.update(context = context, data = RecommenderSeed()) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("TestProducerRecommender")
            .hasMessageContaining("update()")
    }

    @Test
    fun `produced tags a successful result with the recommender class name`() {
        val recommender = TestProducerRecommender()
        val data = TestRecommenderData(recommenderClassName = null)

        val result = recommender.produced(context) { data }

        assertThat(result?.recommenderClassName).isEqualTo("TestProducerRecommender")
    }

    @Test
    fun `produced honors a recommenderClassNameOverride`() {
        val recommender = TestProducerRecommenderWithOverride()
        val data = TestRecommenderData(recommenderClassName = null)

        val result = recommender.produced(context) { data }

        assertThat(result?.recommenderClassName).isEqualTo("OverriddenName")
    }

    @Test
    fun `produced returns null without tagging when block returns null`() {
        val recommender = TestProducerRecommender()

        val result = recommender.produced(context) { null }

        assertThat(result).isNull()
    }

    @Test
    fun `produced isolates a thrown exception and returns null instead of propagating`() {
        val recommender = TestProducerRecommender()

        val result = recommender.produced(context) { error("boom") }

        assertThat(result).isNull()
    }

    @Test
    fun `produced runs block when its class name is part of the page template`() {
        val recommender = TestProducerRecommender()
        val data = TestRecommenderData(recommenderClassName = null)
        val templateContext = UnimplementedLayoutCompilerContext()
        val layoutCompiler = mockk<LayoutCompiler<*>>(relaxed = true)
        val template = mockk<PageTemplate>()
        every { layoutCompiler.getPageTemplate(any()) } returns template
        every { template.orderedRecommenderClassNames(any()) } returns listOf("TestProducerRecommender")
        templateContext.setLayoutCompiler(layoutCompiler)

        val result = recommender.produced(templateContext) { data }

        assertThat(result?.recommenderClassName).isEqualTo("TestProducerRecommender")
    }

    @Test
    fun `produced short-circuits to null without invoking block when its class name is not in the page template`() {
        val recommender = TestProducerRecommender()
        val templateContext = UnimplementedLayoutCompilerContext()
        val layoutCompiler = mockk<LayoutCompiler<*>>(relaxed = true)
        val template = mockk<PageTemplate>()
        every { layoutCompiler.getPageTemplate(any()) } returns template
        every { template.orderedRecommenderClassNames(any()) } returns listOf("SomeOtherRecommender")
        templateContext.setLayoutCompiler(layoutCompiler)

        var blockInvoked = false
        val result = recommender.produced(templateContext) {
            blockInvoked = true
            TestRecommenderData(recommenderClassName = null)
        }

        assertThat(result).isNull()
        assertThat(blockInvoked).isFalse()
    }
}

// Not private: withRecommenderClassName's reflection-based default calls copy() from
// kotlin-reflect's own package, which cannot access a Kotlin top-level private class.
internal data class TestRecommenderData(
    override val identifier: String? = null,
    override val recommenderClassName: String?,
    override val onClickEventName: String? = null,
    override val type: ComponentType? = null,
) : RecommenderData

private class TestProducerRecommender : ComponentProducerRecommender<TestRecommenderData>() {
    override fun convert(
        context: LayoutCompilerContext,
        data: TestRecommenderData,
        batch: TileBatch,
    ): List<Component> = listOf()
}

private class TestProducerRecommenderWithOverride : ComponentProducerRecommender<TestRecommenderData>() {
    override val config = RecommenderConfig(shuffleTokens = true, recommenderClassNameOverride = "OverriddenName")

    override fun convert(
        context: LayoutCompilerContext,
        data: TestRecommenderData,
        batch: TileBatch,
    ): List<Component> = listOf()
}
