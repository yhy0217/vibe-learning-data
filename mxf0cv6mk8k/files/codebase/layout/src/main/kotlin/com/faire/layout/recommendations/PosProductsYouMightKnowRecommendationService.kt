package com.faire.layout.recommendations

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.pos.api.PointOfSaleProductRecommendationsService
import com.faire.layout.OnClickEventNames.POS_PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX
import com.faire.layout.persistence.DbRetailerPosLinkTable
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.shop_integration.RetailerPosLinkEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class PosProductsYouMightKnowRecommendationService @Inject internal constructor(
    private val posProductRecommendationsService: PointOfSaleProductRecommendationsService,
    private val transactor: Transactor,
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
     * Resolves the POS "products you might know" carousel for the given retailer and platform.
     * Returns null when the retailer has no active POS link or there are no recommended products.
     *
     * @param retailerToken the retailer whose POS recommendations to fetch
     * @param platformId request platform id (e.g. "web", "android") used to build the onClick
     *   event name so both the legacy and modern recommenders emit the same name
     */
    fun resolveCarousel(
        retailerToken: Token<RETAILER>,
        platformId: String,
    ): Carousel? {
        val hasActivePosLink = transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbRetailerPosLinkTable) { row ->
                addEq(row.retailerToken, retailerToken)
                addEq(row.status, RetailerPosLinkEvent.Status.LINKED)
            }.exists()
        }
        if (!hasActivePosLink) return null

        val productTokens = posProductRecommendationsService.getRecommendedProducts(retailerToken)
        if (productTokens.isEmpty()) return null

        return Carousel(
            mainText = stringTranslator.get("layout.api.pos_products_you_might_know_carousel.title"),
            onClickEventName = "${platformId}_$POS_PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX",
            productTokens = productTokens,
        )
    }
}
