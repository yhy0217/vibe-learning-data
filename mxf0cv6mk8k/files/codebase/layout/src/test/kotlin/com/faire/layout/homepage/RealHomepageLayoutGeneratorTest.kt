package com.faire.layout.homepage

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout_compiler.ComponentRecommender
import com.faire.layout_compiler.IdentifierBasedComponentRecommender
import com.faire.layout_compiler.RecommenderData
import com.faire.proto.data.LayoutElement
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class RealHomepageLayoutGeneratorTest {
    private val homepageLayoutCompiler = mockk<HomepageLayoutCompiler>()
    private val marketsHomepageLayoutCompiler = mockk<MarketsHomepageLayoutCompiler>()
    private val recommenderA = mockk<IdentifierBasedComponentRecommender<out RecommenderData, out RecommenderData>>()
    private val recommenderB = mockk<IdentifierBasedComponentRecommender<out RecommenderData, out RecommenderData>>()
    private val generator = RealHomepageLayoutGenerator(
        homepageLayoutCompiler = homepageLayoutCompiler,
        marketsHomepageLayoutCompiler = marketsHomepageLayoutCompiler,
    )

    private val marketsIdentifiers = mutableListOf<String>()
    private val marketsRecommenders = mutableListOf<List<ComponentRecommender<out RecommenderData, out RecommenderData>>?>()
    private val marketsIsAsync = mutableListOf<Boolean>()

    @BeforeEach
    fun setUp() {
        every { recommenderA.getRecommenderClassName() } returns "RecommenderA"
        every { recommenderB.getRecommenderClassName() } returns "RecommenderB"
        every { homepageLayoutCompiler.getComponentRecommenders(any(), any()) } returns listOf(recommenderA, recommenderB)
        every { marketsHomepageLayoutCompiler.getComponentRecommenders(any(), any()) } returns listOf(recommenderA, recommenderB)
        every { homepageLayoutCompiler.generateElements(any(), any<List<ComponentRecommender<*, *>>>(), any(), any()) } returns Unit
        every {
            marketsHomepageLayoutCompiler.generateElements(
                capture(marketsIdentifiers),
                captureNullable(marketsRecommenders),
                capture(marketsIsAsync),
                any(),
            )
        } returns Unit
    }

    @Test
    fun `generateLayoutElements accepts markets display page`() {
        generator.generateLayoutElements(
            identifier = "re_test",
            recommenderClassesToRefresh = null,
            isAsyncGeneration = true,
            displayPage = LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2,
        )

        assertThat(marketsIdentifiers).containsExactly("re_test")
        assertThat(marketsRecommenders).hasSize(1)
        assertThat(marketsRecommenders.single()).isNull()
        assertThat(marketsIsAsync).containsExactly(true)
    }

    @Test
    fun `generateLayoutElements filters recommenders for markets page`() {
        generator.generateLayoutElements(
            identifier = "re_test",
            recommenderClassesToRefresh = setOf("RecommenderA"),
            isAsyncGeneration = false,
            displayPage = LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2,
        )

        assertThat(marketsIdentifiers).containsExactly("re_test")
        assertThat(marketsRecommenders.single()).containsExactly(recommenderA)
        assertThat(marketsIsAsync).containsExactly(false)
    }

    @Test
    fun `homepage source places Critical Restocks immediately after Recently Viewed`() {
        assertThat(HomepageRecommenderSource.all.recommenders.map { it.simpleName })
            .containsSequence(
                "RecentlyViewedProductsSduiRecommenderV2",
                "CriticalRestocksSduiRecommender",
            )
    }

    @Test
    fun `markets source places Critical Restocks immediately after Recently Viewed`() {
        assertThat(MarketsHomepageRecommenderSource.all.recommenders.map { it.simpleName })
            .containsSequence(
                "RecentlyViewedProductsSduiRecommenderV2",
                "CriticalRestocksSduiRecommender",
            )
    }

    @Test
    fun `markets header source places the category pills above the hero banners`() {
        assertThat(MarketsHomepageRecommenderSource.header.recommenders.map { it.simpleName })
            .containsExactly(
                "HomepageCategoryPillsProducerRecommender",
                "MarketHeroBannerHomepageRecommender",
                "MarketHeroBannerHomepageSduiProducerRecommender",
            )
    }

    @Test
    fun `generateLayoutElements rejects unsupported display page`() {
        assertThatThrownBy {
            generator.generateLayoutElements(
                identifier = "re_test",
                recommenderClassesToRefresh = null,
                isAsyncGeneration = true,
                displayPage = LayoutElement.DisplayPage.CATEGORY_PAGE,
            )
        }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("Unsupported display page")
    }
}
