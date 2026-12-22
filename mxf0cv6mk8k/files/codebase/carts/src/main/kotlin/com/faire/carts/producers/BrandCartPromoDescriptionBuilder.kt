package com.faire.carts.producers

import com.faire.brand.promos.BrandPromoCalculator
import com.faire.brand.promos.BrandPromoCollectionFetcher.Companion.BRAND_FUNDED_SHOPWIDE_PROGRAMS
import com.faire.brand.promos.BrandPromoCollectionFetcher.Companion.EXPOSED_BRAND_PROMO_COLLECTION_PROGRAMS
import com.faire.brand.promos.BrandPromoDescriptionsV2
import com.faire.brand.promos.BrandPromoDiscountMatcher
import com.faire.brand.promos.CartPromoStatus
import com.faire.brand.promos.CartPromoTextBuilder
import com.faire.brand.promos.FaireFundedPromo
import com.faire.brand.promos.TieredBrandPromoSelector
import com.faire.carts.CartPromoDescriptions
import com.faire.carts.CartSetting.ENABLE_CART_PROMO_IMPROVEMENTS_260506
import com.faire.carts.CoreCartSetting.ENABLE_ON_SALE_CART_PRIORITIZATION_261202
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartRetailer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.proto.carts.PromoDescription
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandPromoCollection.Program.FAIRE_DIRECT_REWARDS
import com.faire.proto.data.BrandPromoCollection.Type.TIERED
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingReason
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class BrandCartPromoDescriptionBuilder @Inject internal constructor(
    private val settings: Settings,
    private val tieredBrandPromoSelector: TieredBrandPromoSelector,
    private val cartPromoDescriptions: CartPromoDescriptions,
    private val brandPromoDiscountMatcher: BrandPromoDiscountMatcher,
    private val brandPromoCalculator: BrandPromoCalculator,
    private val brandPromoDescriptionsV2: BrandPromoDescriptionsV2,
    private val cartPromoTextBuilder: CartPromoTextBuilder,
) {
    fun build(
        retailer: CartRetailer?,
        retailerSessionData: RetailerSessionData,
        promoCollections: Collection<BrandPromoCollection>,
        faireFundedPromo: FaireFundedPromo?,
        brandStats: BrandStats,
        hasFreeShipping: Boolean,
        hasInsiderFreeShipping: Boolean,
        cartPromoStatus: CartPromoStatus?,
    ): PromoDescription {
        val isInCartPromoImprovementsXP = settings.get(retailerSessionData, ENABLE_CART_PROMO_IMPROVEMENTS_260506)
        val isOnSaleCartPrioritizationEnabled =
            settings.get(retailerSessionData, ENABLE_ON_SALE_CART_PRIORITIZATION_261202)
        val promoStatus = cartPromoStatus.takeIf { isOnSaleCartPrioritizationEnabled }

        val catalogBrandPromotions = promoCollections
            .filter { it.type == TIERED && it.program in EXPOSED_BRAND_PROMO_COLLECTION_PROGRAMS }

        return if (catalogBrandPromotions.isNotEmpty()) {
            // At most one BRAND_FUNDED_SHOPWIDE row survives the filter + write-side resolver;
            // pick it to drive the actionPromo CTA, with FDR as the faire-funded fallback.
            val brandPromotionCatalogPromoCollection = catalogBrandPromotions.firstOrNull {
                it.program in BRAND_FUNDED_SHOPWIDE_PROGRAMS
            } ?: catalogBrandPromotions.first { it.program == FAIRE_DIRECT_REWARDS }
            val subTotalToSelectBrandPromo = tieredBrandPromoSelector.getSubtotalToSelectBrandPromo(
                brandPromoCollection = brandPromotionCatalogPromoCollection,
                cartItemsAvailableToShipTotal = brandStats.promoSelectionAvailableToShipTotal(),
                cartItemsTotal = brandStats.promoSelectionItemTotal(),
            )

            val promoMatchRetailer = retailer?.toBrandPromoDescriptionsRetailer()
            val matchedPromoCollections =
                promoCollections.map { brandPromoDiscountMatcher.matchForRetailer(promoMatchRetailer, it) }
            val matchedPromoCollection =
                brandPromoDiscountMatcher.matchForRetailer(promoMatchRetailer, brandPromotionCatalogPromoCollection)
            val alreadyHasFreeShipping = alreadyHasFreeShipping(
                matchedPromoCollection = matchedPromoCollection,
                cartRelevantTotal = subTotalToSelectBrandPromo,
                hasFreeShipping = hasFreeShipping,
            )

            val isForPromotionalEvent = matchedPromoCollections.any { it.promotionalEventType != null }
            val actionPromoOrMinimumDescription = if (brandStats.hasShipmentsAllBelowMinimum()) {
                val alreadyHasFreeShippingForStaticCopy = alreadyHasFreeShipping || hasInsiderFreeShipping
                val staticPromoCollections = if (alreadyHasFreeShippingForStaticCopy) {
                    matchedPromoCollections.mapNotNull { it.removeBrandFreeShipping() }
                } else {
                    matchedPromoCollections
                }
                brandPromoDescriptionsV2.getBrandPromoDiscountProductText(
                    brandToken = brandStats.brandToken,
                    promoInfo = BrandPromoDescriptionsV2.PromoInfo(
                        brandPromoCollections = staticPromoCollections,
                        faireFundedPromo = faireFundedPromo,
                        localDiscount = null,
                    ),
                    insiderBenefits = null,
                    brandPromoRetailer = promoMatchRetailer,
                    promoProductShipAvailabilitiesToInclude = BrandPromoCollection.ProductShipAvailability.entries.toSet(),
                    freeShippingReason = if (hasInsiderFreeShipping) {
                        FreeShippingReason.SELECT_FREE_SHIPPING
                    } else {
                        null
                    },
                    dedupFreeShipping = alreadyHasFreeShippingForStaticCopy,
                )
            } else {
                cartPromoDescriptions.getActionablePromoText(
                    cartAmount = subTotalToSelectBrandPromo,
                    promoCollection = matchedPromoCollection,
                    alreadyHasFreeShipping = alreadyHasFreeShipping,
                    faireFundedPromo = faireFundedPromo,
                    shouldUpdateActionablePromoCopy = isInCartPromoImprovementsXP,
                )
            }

            val formattedActionPromoOrMinimumDescription = if (promoStatus != null) {
                cartPromoTextBuilder.tileDescription(
                    promoStatus = promoStatus,
                    rawPromoDescription = actionPromoOrMinimumDescription,
                )
            } else {
                actionPromoOrMinimumDescription
            }

            PromoDescription(
                earnedPromoOrMinimumDescription = cartPromoDescriptions.getEarnedPromoText(
                    cartAmount = subTotalToSelectBrandPromo,
                    promoCollections = matchedPromoCollections,
                    faireFundedPromo = faireFundedPromo,
                    hasInsiderFreeShipping = hasInsiderFreeShipping,
                ),
                actionPromoOrMinimumDescription = formattedActionPromoOrMinimumDescription,
                isForPromotionalEvent = isForPromotionalEvent,
            )
        } else {
            val faireDiscountDescription = cartPromoDescriptions.getFaireDiscountText(
                faireFundedPromo = faireFundedPromo,
            )

            PromoDescription(
                earnedPromoOrMinimumDescription = faireDiscountDescription,
                isForPromotionalEvent = false,
            )
        }
    }

    private fun alreadyHasFreeShipping(
        matchedPromoCollection: BrandPromoCollection,
        cartRelevantTotal: FaireMoney,
        hasFreeShipping: Boolean,
    ): Boolean {
        val earnedPromo = brandPromoCalculator.getEarnedPromo(cartRelevantTotal, matchedPromoCollection)
        return earnedPromo?.freeShipping == true || hasFreeShipping
    }
}
