package com.faire.layout.brand_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.proto.data.Component
import com.faire.proto.data.WebClientSize
import com.faire.test.Requirement
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageCarouselGateTest {
    @Test
    fun `TemplateOnly allows production and rendering when compiler is absent or includes the recommender`() {
        val byml = BrandPageBrandsYouMayLikeSduiRecommender::class
        val templateOnly = BrandPageCarouselGate.TemplateOnly
        val noCompiler = UnimplementedLayoutCompilerContext()
        val included = contextWithTemplate(byml.simpleName!!)
        val excluded = contextWithTemplate("OtherRecommender")

        assertThat(templateOnly.shouldProduceCarouselData(noCompiler, byml)).isTrue()
        assertThat(templateOnly.shouldProduceCarouselData(included, byml)).isTrue()
        assertThat(templateOnly.shouldRenderCarousel(included, byml)).isTrue()
        assertThat(templateOnly.shouldProduceCarouselData(excluded, byml)).isFalse()
        assertThat(templateOnly.shouldRenderCarousel(excluded, byml)).isFalse()
    }

    @Test
    @Requirement("BPIS-32")
    fun `FeedPlan evaluates carousel data only on insertion pages to determine compacted order`() {
        val gate = feedGate(catalogTotal = 219L)

        val needsData = (1..4).map { page ->
            val context = UnimplementedLayoutCompilerContext().setPageNumber(page)
            gate.shouldProduceCarouselData(context, BrandPageBrandsYouMayLikeSduiRecommender::class)
        }

        assertThat(needsData).containsExactly(false, true, true, false)
    }

    @ParameterizedTest
    @CsvSource("5000, 4, false", "95, 2, true", "30, 1, true", "0, 1, true", "0, 2, false")
    @Requirement("BPIS-32")
    fun `FeedPlan retrieval gate respects product-only pages and collapsed insertions`(
        catalogTotal: Long,
        page: Int,
        expected: Boolean,
    ) {
        val context = UnimplementedLayoutCompilerContext().setPageNumber(page)
        val gate = feedGate(catalogTotal = catalogTotal, pageNumber = page)

        assertThat(gate.shouldProduceCarouselData(context, BrandPageBrandsYouMayLikeSduiRecommender::class))
            .isEqualTo(expected)
    }

    @ParameterizedTest
    @CsvSource("2, true", "3, false")
    @Requirement("BPIS-32")
    fun `FeedPlan render-only gate for BYML cannot move later than its original slot`(
        page: Int,
        expected: Boolean,
    ) {
        val context = contextWithTemplate(BrandPageBrandsYouMayLikeSduiRecommender::class.simpleName!!)
            .setPageNumber(page)
        val gate = feedGate(catalogTotal = 219L, pageNumber = page)

        assertThat(gate.shouldRenderCarousel(context, BrandPageBrandsYouMayLikeSduiRecommender::class))
            .isEqualTo(expected)
    }

    @Test
    fun `produced short-circuits without invoking block when FeedPlan skips the page`() {
        val recommender = TestRecommender()
        val context = UnimplementedLayoutCompilerContext().setPageNumber(1)
        val gate = feedGate(catalogTotal = 5_000L)
        var invoked = false

        val result = gate.produced(recommender, context) {
            invoked = true
            TestGateData()
        }

        assertThat(result).isNull()
        assertThat(invoked).isFalse()
    }

    @Test
    fun `produced runs block and tags recommender class name when allowed`() {
        val recommender = TestRecommender()
        val context = UnimplementedLayoutCompilerContext()

        val result = BrandPageCarouselGate.TemplateOnly.produced(recommender, context) { TestGateData() }

        assertThat(result?.recommenderClassName).isEqualTo("TestRecommender")
    }

    @Test
    fun `BrandPageCarouselPresentation defaults leave visible tile count and Faire Source mode unchanged`() {
        val presentation = UnimplementedLayoutCompilerContext().brandPageCarouselPresentation

        with(presentation) {
            assertThat(renderFaireSourceAsInlineCarousel).isFalse()
            assertThat(visibleTileCount(WebClientSize.MOBILE, 2)).isEqualTo(2)
            assertThat(visibleTileCount(WebClientSize.DESKTOP, 5)).isEqualTo(5)
        }
    }

    @Test
    fun `BrandPageFeedLayoutCompiler presentation adds one visible tile above mobile and enables inline Faire Source`() {
        val feedCompiler = BrandPageFeedLayoutCompiler(mockk(), mockk(), mockk(), mockk(), mockk(), mockk(), mockk())
        val presentation = UnimplementedLayoutCompilerContext()
            .setLayoutCompiler(feedCompiler)
            .brandPageCarouselPresentation

        with(presentation) {
            assertThat(renderFaireSourceAsInlineCarousel).isTrue()
            assertThat(visibleTileCount(WebClientSize.MOBILE, 2)).isEqualTo(2)
            assertThat(visibleTileCount(WebClientSize.TABLET, 4)).isEqualTo(5)
            assertThat(visibleTileCount(WebClientSize.DESKTOP, 5)).isEqualTo(6)
            assertThat(visibleTileCount(WebClientSize.XLARGE_DESKTOP, 6)).isEqualTo(7)
        }
    }

    private fun contextWithTemplate(vararg classNames: String): LayoutCompilerContext {
        val compiler = mockk<LayoutCompiler<*>>(relaxed = true) {
            every { getPageTemplate(any()).orderedRecommenderClassNames(any()) } returns classNames.toList()
        }
        return UnimplementedLayoutCompilerContext().setLayoutCompiler(compiler)
    }

    private class TestRecommender : ComponentProducerRecommender<TestGateData>() {
        override fun convert(
            context: LayoutCompilerContext,
            data: TestGateData,
            batch: TileBatch,
        ): List<Component> = listOf()
    }
}

internal data class TestGateData(
    override val recommenderClassName: String? = null,
) : RecommenderData {
    override val identifier: String? = null
    override val onClickEventName: String? = null
    override val type: ComponentType? = null
}
