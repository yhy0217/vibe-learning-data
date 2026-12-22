package com.faire.layout.logged_out_store_type_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutPriorities
import com.faire.layout.recommendations.LoggedOutPopularByStoreTypeRecommendationService
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Placement.TOP
import com.faire.proto.data.LayoutElement.Type.PRODUCT_TILE_CAROUSEL
import com.faire.proto.data.RetailerNuxGeo
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val STORE_TYPE = "clothing store"

@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutStoreTypePagePopularProductsLayoutElementRecommenderTest {
    private val recommendationService: LoggedOutPopularByStoreTypeRecommendationService = mockk()
    private val recommender = LoggedOutStoreTypePagePopularProductsLayoutElementRecommender(
        loggedOutPopularByStoreTypeRecommendationService = recommendationService,
    )

    private val baseLayoutElement = LayoutElement(
        type = PRODUCT_TILE_CAROUSEL,
        placement = TOP,
        priority = LayoutPriorities.LOGGED_OUT_STORE_TYPE_PAGE_POPULAR_PRODUCTS_CAROUSEL,
    )
    private val populatedLayoutElement = baseLayoutElement.copy(mainText = "Popular products")

    @Test
    fun `recommender assigns priority above the C3 fan carousel`() {
        val elements = recommender.recommend(mockk<LayoutCalculatorContext>(relaxed = true))

        assertThat(elements.single().priority)
            .isEqualTo(LayoutPriorities.LOGGED_OUT_STORE_TYPE_PAGE_POPULAR_PRODUCTS_CAROUSEL)
        assertThat(elements.single().priority)
            .isGreaterThan(LayoutPriorities.LOGGED_OUT_STORE_TYPE_PAGE_TOP_C3_CAROUSEL)
    }

    @Test
    fun `updateOrRemoveElement returns null when context has no store type`() {
        val context = mockk<LayoutCompilerContext> {
            every { loggedOutGoogleStoreType } returns null
            every { loggedOutNuxGeo } returns RetailerNuxGeo.NA
        }

        val result = recommender.updateOrRemoveElement(context, baseLayoutElement)

        assertThat(result).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns null when context has no geo`() {
        val context = mockk<LayoutCompilerContext> {
            every { loggedOutGoogleStoreType } returns STORE_TYPE
            every { loggedOutNuxGeo } returns null
        }

        val result = recommender.updateOrRemoveElement(context, baseLayoutElement)

        assertThat(result).isNull()
    }

    @Test
    fun `updateOrRemoveElement delegates to the recommendation service when context is populated`() {
        val context = mockk<LayoutCompilerContext> {
            every { loggedOutGoogleStoreType } returns STORE_TYPE
            every { loggedOutNuxGeo } returns RetailerNuxGeo.EU
        }
        every {
            recommendationService.getCarousel(
                googleStoreType = STORE_TYPE,
                geo = RetailerNuxGeo.EU,
                baseLayoutElement = baseLayoutElement,
            )
        } returns populatedLayoutElement

        val result = recommender.updateOrRemoveElement(context, baseLayoutElement)

        assertThat(result).isEqualTo(populatedLayoutElement)
    }
}
