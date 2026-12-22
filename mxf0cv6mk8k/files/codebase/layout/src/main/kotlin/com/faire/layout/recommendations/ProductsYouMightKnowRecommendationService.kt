package com.faire.layout.recommendations

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.layout.OnClickEventNames.PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX
import com.faire.localization.StringTranslator
import com.faire.retailers.RetailerProductRecommendationsService
import com.faire.retailers.nux.NuxSetting.NUX_SIGNAL_PYMK_CAROUSEL_SHUFFLE_PARAMS
import com.faire.retailers.nux.ProductsYouMightKnowEligibilityChecker
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductsYouMightKnowRecommendationService @Inject internal constructor(
    private val settings: Settings,
    private val productsYouMightKnowEligibilityChecker: ProductsYouMightKnowEligibilityChecker,
    private val retailerProductRecommendationsService: RetailerProductRecommendationsService,
    private val stringTranslator: StringTranslator,
) {
    /**
     * Carousel payload independent of [com.faire.proto.data.LayoutElement] so legacy and
     * modernized recommenders can share data fetching and eligibility checks during the
     * migration off LayoutElement.
     */
    data class Carousel(
        val mainText: String,
        val onClickEventName: String,
        val productTokens: List<Token<PRODUCT>>,
    )

    /**
     * Resolves the PYMK carousel for the given retailer and platform, applying all NUX
     * eligibility checks. Returns null when the carousel should not be shown.
     *
     * @param retailerToken the retailer whose recommendations to fetch
     * @param retailerCreatedAtMillis epoch-millis for the retailer sign-up — supply
     *   [com.faire.layout_compiler.LayoutCompilerContext.retailer]'s `createdAtMillis`
     * @param platformId request platform id (e.g. "web", "android") used to build the
     *   onClick event name so both the legacy and modern recommenders emit the same name
     * @param currentProductToken the product whose page is being rendered, excluded from the
     *   recommendations. Null on surfaces that are not anchored to a single product (e.g. the
     *   brand page).
     */
    fun resolveCarousel(
        retailerToken: Token<RETAILER>,
        retailerCreatedAtMillis: Long,
        platformId: String,
        currentProductToken: Token<PRODUCT>? = null,
    ): Carousel? {
        if (!productsYouMightKnowEligibilityChecker.isEligible(
                retailerToken = retailerToken,
                retailerCreatedAtMillis = retailerCreatedAtMillis,
            )
        ) {
            return null
        }
        val productTokens = retailerProductRecommendationsService.getProductsYouMightKnow(
            retailerToken = retailerToken,
            shuffleParams = settings.get(NUX_SIGNAL_PYMK_CAROUSEL_SHUFFLE_PARAMS),
            currentProductToken = currentProductToken,
        )
        if (productTokens.isEmpty()) return null
        return Carousel(
            mainText = stringTranslator.get("layout.api.products_you_might_know_carousel.title"),
            onClickEventName = "${platformId}_$PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX",
            productTokens = productTokens,
        )
    }

    companion object {
        const val PRODUCTS_YOU_MIGHT_KNOW_MIN_TILES = 3
    }
}
