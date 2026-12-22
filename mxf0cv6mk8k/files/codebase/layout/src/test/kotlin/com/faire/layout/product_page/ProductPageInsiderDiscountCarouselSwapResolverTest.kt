package com.faire.layout.product_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OnClickEventNames.INSIDER_DISCOUNT_PRODUCTS_CAROUSEL_SUFFIX
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutElementRecommenderData
import com.faire.layout_compiler.RecommenderData
import com.faire.proto.data.LayoutElement
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageInsiderDiscountCarouselSwapResolverTest {
    @get:Rule val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    @Test
    fun `isInsiderDiscountCarouselPresent returns true when insider discount carousel data is present`() {
        val insiderDiscountData = LayoutElementRecommenderData(
            layoutElement = LayoutElement(
                onClickEventName = "web_$INSIDER_DISCOUNT_PRODUCTS_CAROUSEL_SUFFIX",
            ),
            layoutElementIdentifier = null,
            layoutElementRecommenderClassName = ProductPageInsiderDiscountSduiProducerRecommender::class.java.simpleName,
        )

        assertThat(
            ProductPageInsiderDiscountCarouselSwapResolver.isInsiderDiscountCarouselPresent(
                listOf<RecommenderData>(insiderDiscountData),
            ),
        ).isTrue()
    }

    @Test
    fun `isInsiderDiscountCarouselPresent returns false for the control arm assignment carrier`() {
        val assignmentCarrierData = ProductPageInsiderDiscountSduiUpdatedData(
            recommenderClassName = ProductPageInsiderDiscountSduiProducerRecommender::class.java.simpleName,
            onClickEventName = "web_$INSIDER_DISCOUNT_PRODUCTS_CAROUSEL_SUFFIX",
            recoveryKeys = listOf(),
            showVerticalImagery = null,
            type = ComponentType.NO_OP_LAYOUT_ELEMENT,
        )

        assertThat(
            ProductPageInsiderDiscountCarouselSwapResolver.isInsiderDiscountCarouselPresent(
                listOf<RecommenderData>(assignmentCarrierData),
            ),
        ).isFalse()
    }

    @Test
    fun `isInsiderDiscountCarouselPresent returns false when insider discount carousel data is absent`() {
        val recommenderClassName = ProductPageProductsYouMightKnowSduiProducerRecommender::class.java.simpleName
        val pymkData = LayoutElementRecommenderData(
            layoutElement = LayoutElement(onClickEventName = "web_products_you_might_know"),
            layoutElementIdentifier = null,
            layoutElementRecommenderClassName = recommenderClassName,
        )

        assertThat(
            ProductPageInsiderDiscountCarouselSwapResolver.isInsiderDiscountCarouselPresent(
                listOf<RecommenderData>(pymkData),
            ),
        ).isFalse()
    }
}
