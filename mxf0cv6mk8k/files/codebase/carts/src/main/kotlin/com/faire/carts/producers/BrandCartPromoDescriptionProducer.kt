package com.faire.carts.producers

import com.faire.brand.promos.BrandPromoDescriptions.BrandPromoDescriptionsRetailer
import com.faire.brand.promos.BrandPromoDescriptionsV2
import com.faire.brand.promos.BrandPromoDiscountMatcher
import com.faire.carts.CartSetting.ENABLE_CART_PROMO_IMPROVEMENTS_260506
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.filterNotNullValues
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.FreeShippingReason
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val ALL_SHIP_AVAILABILITIES = BrandPromoCollection.ProductShipAvailability.entries.toSet()

@Singleton
@TagProductArea(ProductArea.CART)
internal class BrandCartPromoDescriptionProducer @Inject constructor(
    private val brandPromoDescriptionsV2: BrandPromoDescriptionsV2,
    private val brandPromoDiscountMatcher: BrandPromoDiscountMatcher,
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(
        brandTokens: Set<Token<BRAND>>,
        brandPromoCollectionsByBrandToken: Map<Token<BRAND>, List<BrandPromoCollection>>,
        insiderBenefitsByBrandToken: Map<Token<BRAND>, ApplicableMembershipBenefits>,
        brandPromoDescriptionsRetailer: BrandPromoDescriptionsRetailer,
        freeShippingReasonsByBrandToken: Map<Token<BRAND>, FreeShippingReason>,
        sessionData: SessionData,
    ): Map<Token<BRAND>, String> {
        val isEnabled = RetailerSessionData.fromSessionData(sessionData)
            ?.let { settings.get(it, ENABLE_CART_PROMO_IMPROVEMENTS_260506) }
            ?: return mapOf()
        if (!isEnabled) return mapOf()

        return brandTokens.associate { brandToken ->
            val promoCollections = brandPromoCollectionsByBrandToken[brandToken] ?: return@associate brandToken to null
            val insiderWinsFreeShipping = insiderWinsFreeShipping(
                brandToken = brandToken,
                freeShippingReasonsByBrandToken = freeShippingReasonsByBrandToken,
            )
            // When Insider free shipping wins, strip the brand promo's free shipping at the data level so the
            // description does not duplicate the free-shipping message already conveyed by the Insider label.
            // The description generator only hides free-shipping text via a query param, so passing the dedup
            // flag alone is not enough to remove it.
            val matchedCollections = promoCollections
                .map { brandPromoDiscountMatcher.match(it) }
                .let { matched ->
                    if (insiderWinsFreeShipping) matched.mapNotNull { it.removeBrandFreeShipping() } else matched
                }

            val promoText = brandPromoDescriptionsV2.getBrandPromoDiscountProductText(
                brandToken = brandToken,
                promoInfo = BrandPromoDescriptionsV2.PromoInfo(
                    brandPromoCollections = matchedCollections,
                    faireFundedPromo = null,
                    localDiscount = null,
                ),
                insiderBenefits = if (!insiderWinsFreeShipping) {
                    null
                } else {
                    insiderBenefitsByBrandToken[brandToken]
                },
                brandPromoRetailer = brandPromoDescriptionsRetailer,
                promoProductShipAvailabilitiesToInclude = ALL_SHIP_AVAILABILITIES,
                freeShippingReason = if (insiderWinsFreeShipping) {
                    freeShippingReasonsByBrandToken[brandToken] ?: FreeShippingReason.SELECT_FREE_SHIPPING
                } else {
                    null
                },
                dedupFreeShipping = insiderWinsFreeShipping,
            )

            brandToken to promoText
        }.filterNotNullValues()
    }

    private fun insiderWinsFreeShipping(
        brandToken: Token<BRAND>,
        freeShippingReasonsByBrandToken: Map<Token<BRAND>, FreeShippingReason>,
    ): Boolean = freeShippingReasonsByBrandToken[brandToken] != null
}
