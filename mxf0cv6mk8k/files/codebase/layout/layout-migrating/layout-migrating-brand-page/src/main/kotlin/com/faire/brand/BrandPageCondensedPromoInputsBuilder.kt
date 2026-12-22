package com.faire.brand

import com.faire.brand.promos.BrandPromoStringCalculator
import com.faire.brand.promos.PromoDisplayInfo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.LayoutSetting.BRAND_PAGE_GFS_PROMO_CARD_DNH_261027
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.Brand
import com.faire.proto.data.Retailer
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.brand.promos.FaireFundedPromo as FaireFundedPromoData

data class BrandPageCondensedPromoBundle(
    val condensedResults: BrandPromoStringCalculator.BrandPromoDisplayResults,
    val guaranteedFreeShippingBanner: PromoDisplayInfo?,
    val suppressInsiderCard: Boolean = false,
)

@Singleton
class BrandPageCondensedPromoInputsBuilder @Inject internal constructor(
    private val brandPromoStringCalculator: BrandPromoStringCalculator,
    private val brandPageFreeShippingDataFetcher: BrandPageFreeShippingDataFetcher,
    private val settings: Settings,
    private val sessionDataProvider: SessionDataProvider,
) {
    fun build(
        brand: Brand,
        retailer: Retailer?,
        freeShippingData: BrandPageFreeShippingData,
        insiderBrandBenefits: Map<Token<BRAND>, ApplicableMembershipBenefits>,
        faireFundedPromos: List<FaireFundedPromoData>,
        marketHeaderStringsEnabled: Boolean = false,
        hasInsiderFreeShippingOverride: Boolean? = null,
        suppressInsiderCard: Boolean = false,
        hideFaireFundedFreeShipping: Boolean = false,
        appendGuaranteedFreeShippingPromoCard: Boolean = false,
    ): BrandPageCondensedPromoBundle {
        val brandToken = brand.token!!.toToken<BRAND>()
        val guaranteedFreeShippingBanner = freeShippingData.freeShippingInfo?.let { freeShippingInfo ->
            brandPageFreeShippingDataFetcher.getFreeShippingPromoDisplayInfo(
                brandName = brand.name!!,
                retailer = retailer,
                freeShippingInfo = freeShippingInfo,
                insiderBrandBenefit = insiderBrandBenefits[brandToken],
            )
        }
        val brandPromoDisplayData = brandPromoStringCalculator.getCondensedBrandPromoDisplayResultsForBrand(
            brand = brand,
            retailer = retailer,
            faireFundedPromos = faireFundedPromos,
            hasInsiderFreeShipping = hasInsiderFreeShippingOverride ?: brandPageFreeShippingDataFetcher.getInsiderFreeShipping(
                brandToken,
                retailer,
                insiderBrandBenefits,
            ),
            guaranteedFreeShippingBanner = guaranteedFreeShippingBanner,
            applicableMembershipBenefits = insiderBrandBenefits[brandToken],
            isBrandPage = true,
            marketHeaderStringsEnabled = marketHeaderStringsEnabled,
            hideFaireFundedFreeShipping = hideFaireFundedFreeShipping,
        )
        val guaranteedFreeShippingCard = freeShippingData.freeShippingInfo
            ?.takeIf { appendGuaranteedFreeShippingPromoCard && isGfsPromoCardEnabled() }
            ?.let { freeShippingInfo ->
                brandPageFreeShippingDataFetcher.getGuaranteedFreeShippingPromoCard(
                    retailer = retailer,
                    freeShippingInfo = freeShippingInfo,
                    insiderBrandBenefit = insiderBrandBenefits[brandToken],
                )
            }
        val condensedResults = if (guaranteedFreeShippingCard == null) {
            brandPromoDisplayData
        } else {
            brandPromoDisplayData.copy(
                promoDisplayInfos = brandPromoDisplayData.promoDisplayInfos + guaranteedFreeShippingCard,
            )
        }
        return BrandPageCondensedPromoBundle(
            condensedResults = condensedResults,
            guaranteedFreeShippingBanner = guaranteedFreeShippingBanner,
            suppressInsiderCard = suppressInsiderCard,
        )
    }

    fun computeEvergreenFreeShippingDisplayInfo(
        brand: Brand,
        retailer: Retailer?,
        freeShippingData: BrandPageFreeShippingData,
        insiderBrandBenefits: Map<Token<BRAND>, ApplicableMembershipBenefits>,
        faireFundedPromos: List<FaireFundedPromoData>,
    ): PromoDisplayInfo? {
        val bundle = build(
            brand = brand,
            retailer = retailer,
            freeShippingData = freeShippingData,
            insiderBrandBenefits = insiderBrandBenefits,
            faireFundedPromos = faireFundedPromos,
        )
        return bundle.condensedResults.evergreenFreeShippingDisplayInfo
            ?: bundle.guaranteedFreeShippingBanner
    }

    private fun isGfsPromoCardEnabled(): Boolean {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get()) ?: return false
        return settings.getAndRecordAssignment(retailerSessionData, BRAND_PAGE_GFS_PROMO_CARD_DNH_261027)
    }
}
