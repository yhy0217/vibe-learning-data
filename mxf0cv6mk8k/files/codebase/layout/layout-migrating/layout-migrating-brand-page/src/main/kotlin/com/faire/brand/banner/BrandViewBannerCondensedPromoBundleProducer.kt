@file:TagProductArea(ProductArea.BRAND_PAGE_HEADER)

package com.faire.brand.banner

import com.faire.brand.BrandPageCondensedPromoBundle
import com.faire.brand.BrandPageCondensedPromoInputsBuilder
import com.faire.brand.BrandPageFreeShippingData
import com.faire.brand.promos.FaireFundedPromo
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_DISCOUNT_BPS
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FIRST_ORDER_WAIVED_THRESHOLD
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_OPENING_ORDER_DISCOUNT
import com.faire.proto.data.Brand
import com.faire.proto.data.Retailer
import com.faire.settings.BrandViewSetting.BRAND_PAGE_HEADER_OPTIMIZATION_XP_260310
import com.faire.settings.Settings
import com.faire.shipments.FreeShippingService
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val BENEFIT_TYPES_ALLOWED_FOR_INSIDER_PROMO_IN_UPDATED_HEADER_BANNER = setOf(
    INSIDER_DISCOUNT_BPS,
    INSIDER_OPENING_ORDER_DISCOUNT,
    INSIDER_FIRST_ORDER_WAIVED_THRESHOLD,
)

@Singleton
class BrandViewBannerCondensedPromoBundleProducer @Inject internal constructor(
    private val settings: Settings,
    private val brandPageCondensedPromoInputsBuilder: BrandPageCondensedPromoInputsBuilder,
    private val freeShippingService: FreeShippingService,
) : Producer {

    @Produces
    fun produce(
        brand: Brand,
        sessionData: SessionData,
        retailer: Retailer?,
        freeShippingData: BrandPageFreeShippingData,
        faireFundedPromos: List<FaireFundedPromo>,
        applicableMembershipBenefits: ApplicableMembershipBenefits?,
    ): BrandPageCondensedPromoBundle {
        val brandToken = brand.token!!.toToken<BRAND>()
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData)
        val headerOptimizationEnabled = settings.get(sessionData, BRAND_PAGE_HEADER_OPTIMIZATION_XP_260310)

        val insiderBrandBenefits = applicableMembershipBenefits
            ?.let { mapOf(brandToken to it) }
            .orEmpty()

        val dedupDecision = if (!headerOptimizationEnabled) {
            BrandPageFreeShippingDedupResolver.resolve(retailer, brand, freeShippingService, settings)
        } else {
            null
        }

        return brandPageCondensedPromoInputsBuilder.build(
            brand = brand,
            retailer = retailer,
            freeShippingData = freeShippingData,
            insiderBrandBenefits = if (shouldFilterInsiderPromosForUpdatedBanner(retailerSessionData, insiderBrandBenefits[brandToken])) {
                mapOf()
            } else {
                insiderBrandBenefits
            },
            faireFundedPromos = faireFundedPromos,
            marketHeaderStringsEnabled = headerOptimizationEnabled,
            hasInsiderFreeShippingOverride = dedupDecision?.hideBrandPromoFreeShipping,
            suppressInsiderCard = dedupDecision?.suppressInsiderCard == true,
            hideFaireFundedFreeShipping = dedupDecision?.hideFaireFundedFreeShipping == true,
            appendGuaranteedFreeShippingPromoCard = true,
        )
    }

    private fun shouldFilterInsiderPromosForUpdatedBanner(
        retailerSessionData: RetailerSessionData?,
        applicableMembershipBenefits: ApplicableMembershipBenefits?,
    ): Boolean {
        return retailerSessionData != null &&
            applicableMembershipBenefits != null &&
            applicableMembershipBenefits.benefits.none { it in BENEFIT_TYPES_ALLOWED_FOR_INSIDER_PROMO_IN_UPDATED_HEADER_BANNER } &&
            settings.get(retailerSessionData, BRAND_PAGE_HEADER_OPTIMIZATION_XP_260310)
    }
}
