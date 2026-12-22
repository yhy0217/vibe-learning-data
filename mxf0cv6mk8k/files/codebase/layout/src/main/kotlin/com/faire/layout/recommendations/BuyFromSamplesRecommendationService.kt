package com.faire.layout.recommendations

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.LayoutBrandPageSettings.BRAND_PAGE_BUY_FROM_SAMPLES_LAYOUT_ELEMENT_TYPE
import com.faire.layout.brand_page.BuyItAgainRecommenderService
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Type.HIGHLIGHTED_PRODUCTS_CAROUSEL
import com.faire.samples.BrandSampleProgramFetcher
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SAMPLES_RETAILER)
class BuyFromSamplesRecommendationService @Inject internal constructor(
    private val brandSampleProgramFetcher: BrandSampleProgramFetcher,
    private val buyItAgainRecommenderService: BuyItAgainRecommenderService,
    private val settings: Settings,
) {
    data class Carousel(
        val productTokens: List<Token<PRODUCT>>,
        val carouselType: LayoutElement.Type,
    )

    fun resolveCarousel(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        retailerSessionData: RetailerSessionData,
        useLeanProductTiles: Boolean,
    ): Carousel? {
        val canShowBuyItAgain = buyItAgainRecommenderService.hasProductTokensForBrandWithOrderHistory(
            retailerToken = retailerToken,
            brandToken = brandToken,
        )
        if (canShowBuyItAgain) return null

        val sampledProducts = brandSampleProgramFetcher.getSampledProductsFromBrand(retailerToken, brandToken)
        if (sampledProducts.isEmpty()) return null

        val carouselType = if (useLeanProductTiles) {
            HIGHLIGHTED_PRODUCTS_CAROUSEL
        } else {
            settings.get(retailerSessionData, BRAND_PAGE_BUY_FROM_SAMPLES_LAYOUT_ELEMENT_TYPE)
        }

        return Carousel(
            productTokens = sampledProducts,
            carouselType = carouselType,
        )
    }
}
