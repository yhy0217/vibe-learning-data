package com.faire.brand.header

import com.faire.brand.BrandPageCondensedPromoInputsBuilder
import com.faire.brand.BrandPageFreeShippingData
import com.faire.brand.promos.PromoDisplayInfo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.Brand
import com.faire.proto.data.Retailer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.brand.promos.FaireFundedPromo as FaireFundedPromoData

@Singleton
class BrandPageEvergreenFreeShippingDisplayInfoProducer @Inject internal constructor(
    private val brandPageCondensedPromoInputsBuilder: BrandPageCondensedPromoInputsBuilder,
) : Producer {
    @Produces
    fun produce(
        brand: Brand,
        retailer: Retailer?,
        freeShippingData: BrandPageFreeShippingData,
        faireFundedPromos: List<FaireFundedPromoData>,
        applicableMembershipBenefits: ApplicableMembershipBenefits?,
    ): PromoDisplayInfo? {
        val insiderBrandBenefits = insiderBenefitsMap(retailer, brand, applicableMembershipBenefits)
        return brandPageCondensedPromoInputsBuilder.computeEvergreenFreeShippingDisplayInfo(
            brand = brand,
            retailer = retailer,
            freeShippingData = freeShippingData,
            insiderBrandBenefits = insiderBrandBenefits,
            faireFundedPromos = faireFundedPromos,
        )
    }

    private fun insiderBenefitsMap(
        retailer: Retailer?,
        brand: Brand,
        applicableMembershipBenefits: ApplicableMembershipBenefits?,
    ): Map<Token<BRAND>, ApplicableMembershipBenefits> {
        if (retailer == null) return mapOf()
        val brandToken = brand.token!!.toToken<BRAND>()
        return applicableMembershipBenefits?.let { mapOf(brandToken to it) } ?: mapOf()
    }
}
