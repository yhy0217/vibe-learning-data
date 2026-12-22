package com.faire.layout.product_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LayoutElementRecommenderData
import com.faire.proto.data.LayoutElement
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageInsiderDiscountFinalAdjustmentTest {
    @get:Rule val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val context = mockk<LayoutCompilerContext>(relaxed = true)

    private val pymkSduiRecommender = ProductPageProductsYouMightKnowSduiProducerRecommender(
        productsYouMightKnowRecommendationService = mockk(relaxed = true),
        productCarouselBuilder = mockk(relaxed = true),
        genericServerDrivenLayoutConverter = mockk(relaxed = true),
        renderableTileAdaptorResolver = mockk(relaxed = true),
        carouselTileParityResolver = mockk(relaxed = true),
        recommendationSubtitleResolver = mockk(relaxed = true),
        stringTranslator = mockk(relaxed = true),

    )

    @Test
    fun `pymk finalAdjustment suppresses carousel when insider discount carousel is present`() {
        val pymkData = pymkSduiData()
        val insiderDiscountData = layoutElementData(
            onClickEventName = "web_insider_discount_products",
            recommenderClassName = ProductPageInsiderDiscountSduiProducerRecommender::class.java.simpleName,
        )

        val result = pymkSduiRecommender.finalAdjustment(
            context = context,
            ownData = pymkData,
            allRecommenderData = listOf(pymkData, insiderDiscountData),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `pymk finalAdjustment keeps carousel when insider discount carousel is absent`() {
        val pymkData = pymkSduiData()

        val result = pymkSduiRecommender.finalAdjustment(
            context = context,
            ownData = pymkData,
            allRecommenderData = listOf(pymkData),
        )

        assertThat(result).isEqualTo(pymkData)
    }

    private fun pymkSduiData(): ProductPageProductsYouMightKnowSduiData {
        return ProductPageProductsYouMightKnowSduiData(
            recommenderClassName = ProductPageProductsYouMightKnowSduiProducerRecommender::class.java.simpleName,
            onClickEventName = "web_products_you_might_know",
            mainText = "Products you might know",
            recoveryKeys = listOf(),
        )
    }

    private fun layoutElementData(
        onClickEventName: String,
        recommenderClassName: String,
    ): LayoutElementRecommenderData {
        return LayoutElementRecommenderData(
            layoutElement = LayoutElement(onClickEventName = onClickEventName),
            layoutElementIdentifier = null,
            layoutElementRecommenderClassName = recommenderClassName,
        )
    }
}
