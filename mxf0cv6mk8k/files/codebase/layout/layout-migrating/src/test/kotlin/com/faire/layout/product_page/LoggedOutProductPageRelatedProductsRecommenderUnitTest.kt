package com.faire.layout.product_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.layout.LayoutSetting.MIGRATE_LOGGED_OUT_PDP_RELATED_PRODUCTS_261022
import com.faire.layout.OnClickEventNames.LOGGED_OUT_PDP_SIMILAR_PRODUCTS_CAROUSEL
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Placement.ABOVE_TITLE
import com.faire.proto.data.LayoutElement.Type.PRODUCT_PAGE_HEADER_CAROUSEL
import com.faire.proto.data.RpcProduct
import com.faire.settings.Settings
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val COMPONENT_NAME = "web$LOGGED_OUT_PDP_SIMILAR_PRODUCTS_CAROUSEL"
private const val CAROUSEL_TITLE_STRING_KEY = "layout.api.product.similar-products-carousel.title"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class LoggedOutProductPageRelatedProductsRecommenderUnitTest {
    @get:Rule val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val settings = mockk<Settings>()
    private val recommendationService = mockk<LoggedOutProductPageRelatedProductsRecommendationService>()
    private val context = mockk<LayoutCompilerContext>(relaxed = true)

    private val recommender = LoggedOutProductPageRelatedProductsRecommender(
        settings = settings,
        relatedProductsRecommendationService = recommendationService,
    )

    @Before
    fun setUp() {
        stubMigration(enabled = false)
    }

    @Test
    fun `populates the element from the shared service`() {
        val rpcProducts = List(5) { RpcProduct(token = "p_$it", productCandidateId = "candidate_$it") }
        every { recommendationService.resolveCarousel(context) } returns
            LoggedOutProductPageRelatedProductsRecommendationService.Carousel(
                mainText = CAROUSEL_TITLE_STRING_KEY,
                onClickEventName = COMPONENT_NAME,
                productTokens = rpcProducts.mapNotNull { it.token },
                rpcProducts = rpcProducts,
                postSlottingCandidateSetId = null,
            )

        with(recommender.updateOrRemoveElement(context, LayoutElement())!!) {
            assertThat(type).isEqualTo(PRODUCT_PAGE_HEADER_CAROUSEL)
            assertThat(placement).isEqualTo(ABOVE_TITLE)
            assertThat(mainText).isEqualTo(CAROUSEL_TITLE_STRING_KEY)
            assertThat(onClickEventName).isEqualTo(COMPONENT_NAME)
            assertThat(tokens).containsExactlyElementsOf(rpcProducts.map { it.token })
            assertThat(this.rpcProducts).isEqualTo(rpcProducts)
        }
    }

    @Test
    fun `removes the element when the shared service finds no carousel`() {
        every { recommendationService.resolveCarousel(context) } returns null

        assertThat(recommender.updateOrRemoveElement(context, LayoutElement())).isNull()
    }

    @Test
    fun `yields to the modern recommender when the migration setting is on`() {
        stubMigration(enabled = true)

        assertThat(recommender.updateOrRemoveElement(context, LayoutElement())).isNull()
        verify(exactly = 0) { recommendationService.resolveCarousel(any()) }
    }

    private fun stubMigration(enabled: Boolean) {
        every { settings.get(any<SessionData>(), MIGRATE_LOGGED_OUT_PDP_RELATED_PRODUCTS_261022) } returns enabled
    }
}
