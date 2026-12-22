package com.faire.layout.brand_page

import com.faire.api.isInstanceOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.brand_page.producers.NavCarouselProducer.NavCarousel
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.Component
import com.faire.search.SearchBrandProductsClient
import com.faire.test.Requirement
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageFeedNavCarouselRecommenderTest {
    private val recommender = BrandPageFeedNavCarouselRecommender()
    private val searchResponse = mockk<SearchBrandProductsClient.SearchBrandProductResponse>()

    @Test
    @Requirement("BPIS-26")
    fun `renders the graph-produced nav carousel`() {
        val carousel = Component(carouselComponent = CarouselComponent())
        val data = recommender.produces(
            context(),
            searchResponse,
            Result.success(NavCarousel(component = carousel)),
        )

        assertThat(data).isInstanceOf<BrandPageFeedComponentData>()
        with(data as BrandPageFeedComponentData) {
            assertThat(recommenderClassName).isEqualTo(recommender.getRecommenderClassName())
            assertThat(recommender.convert(context(), this, mockk<TileBatch>(relaxed = true)))
                .containsExactly(carousel)
        }
    }

    @Test
    fun `produces nothing when the gates hide the nav carousel`() {
        assertThat(recommender.produces(context(), searchResponse, Result.success(NavCarousel(component = null))))
            .isNull()
    }

    @Test
    fun `produces nothing when the navigation lookup fails`() {
        val failed = Result.failure<NavCarousel>(RuntimeException("nav lookup failed"))

        assertThat(recommender.produces(context(), searchResponse, failed)).isNull()
    }

    private fun context(): LayoutCompilerContext {
        val context = mockk<LayoutCompilerContext>(relaxed = true)
        every { context.layoutCompiler } returns null
        return context
    }
}
