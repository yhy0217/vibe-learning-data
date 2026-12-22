package com.faire.layout.recommendations

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.retailers.RetailerProductRecommendationsService
import com.faire.retailers.nux.NuxSetting.NUX_SIGNAL_PYMK_CAROUSEL_SHUFFLE_PARAMS
import com.faire.retailers.nux.NuxSignalCarouselShufflingParams
import com.faire.retailers.nux.ProductsYouMightKnowEligibilityChecker
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val CAROUSEL_TITLE_STRING_KEY = "layout.api.products_you_might_know_carousel.title"

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class ProductsYouMightKnowRecommendationServiceTest {
    private val settings: Settings = mockk()
    private val productsYouMightKnowEligibilityChecker: ProductsYouMightKnowEligibilityChecker = mockk()
    private val retailerProductRecommendationsService: RetailerProductRecommendationsService = mockk()
    private val stringTranslator: StringTranslator = mockk()
    private val service = ProductsYouMightKnowRecommendationService(
        settings = settings,
        productsYouMightKnowEligibilityChecker = productsYouMightKnowEligibilityChecker,
        retailerProductRecommendationsService = retailerProductRecommendationsService,
        stringTranslator = stringTranslator,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val currentProductToken = Token.generate<PRODUCT>()
    private val recommendedProductTokens = List(3) { Token.generate<PRODUCT>() }
    private val shuffleParams = NuxSignalCarouselShufflingParams(decayRate = 0.02, standardDeviation = 0.0)
    private val retailerCreatedAtMillis = DateTime(2026, 1, 1, 0, 0).millis

    init {
        every { settings.get(NUX_SIGNAL_PYMK_CAROUSEL_SHUFFLE_PARAMS) } returns shuffleParams
        every {
            productsYouMightKnowEligibilityChecker.isEligible(
                retailerToken = retailerToken,
                retailerCreatedAtMillis = retailerCreatedAtMillis,
            )
        } returns true
        every { stringTranslator.get(CAROUSEL_TITLE_STRING_KEY) } returns "Products you might know"
        givenRecommendations(currentProductToken = null, productTokens = recommendedProductTokens)
        givenRecommendations(currentProductToken = currentProductToken, productTokens = recommendedProductTokens)
    }

    @Test
    fun `resolveCarousel returns the carousel copy, click event name, and product tokens`() {
        val carousel = service.resolveCarousel(
            retailerToken = retailerToken,
            retailerCreatedAtMillis = retailerCreatedAtMillis,
            platformId = "web",
        )

        with(carousel!!) {
            assertThat(mainText).isEqualTo("Products you might know")
            assertThat(onClickEventName).isEqualTo("web_products_you_might_know")
            assertThat(productTokens).containsExactlyElementsOf(recommendedProductTokens)
        }
    }

    @Test
    fun `resolveCarousel excludes the product being viewed when one is supplied`() {
        val carousel = service.resolveCarousel(
            retailerToken = retailerToken,
            retailerCreatedAtMillis = retailerCreatedAtMillis,
            platformId = "android",
            currentProductToken = currentProductToken,
        )

        assertThat(carousel!!.onClickEventName).isEqualTo("android_products_you_might_know")
        assertThat(carousel.productTokens).containsExactlyElementsOf(recommendedProductTokens)
    }

    @Test
    fun `resolveCarousel returns null when the retailer is not eligible`() {
        every {
            productsYouMightKnowEligibilityChecker.isEligible(
                retailerToken = retailerToken,
                retailerCreatedAtMillis = retailerCreatedAtMillis,
            )
        } returns false

        val carousel = service.resolveCarousel(
            retailerToken = retailerToken,
            retailerCreatedAtMillis = retailerCreatedAtMillis,
            platformId = "web",
            currentProductToken = currentProductToken,
        )

        assertThat(carousel).isNull()
    }

    @Test
    fun `resolveCarousel returns null when there are no recommendations left`() {
        givenRecommendations(currentProductToken = currentProductToken, productTokens = listOf())

        val carousel = service.resolveCarousel(
            retailerToken = retailerToken,
            retailerCreatedAtMillis = retailerCreatedAtMillis,
            platformId = "web",
            currentProductToken = currentProductToken,
        )

        assertThat(carousel).isNull()
    }

    private fun givenRecommendations(
        currentProductToken: Token<PRODUCT>?,
        productTokens: List<Token<PRODUCT>>,
    ) {
        every {
            retailerProductRecommendationsService.getProductsYouMightKnow(
                retailerToken = retailerToken,
                shuffleParams = shuffleParams,
                currentProductToken = currentProductToken,
            )
        } returns productTokens
    }
}
