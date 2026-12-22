package com.faire.brand.header

import com.faire.brand.header.producer_qualifiers.IsFbfBenefitsRetailer
import com.faire.brand.promos.PromoDisplayInfo
import com.faire.brand.seams.BrandPageShippingDetailsFactory
import com.faire.common.TokenType.BRAND
import com.faire.common.filterNotNullValues
import com.faire.common.toToken
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.Brand
import com.faire.proto.data.Retailer
import com.faire.proto.data.ShippingDetails
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class BrandViewHeaderShippingDetailsProducer @Inject internal constructor(
    private val shippingDetailsFactory: BrandPageShippingDetailsFactory,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
) : Producer {
    @Produces
    fun produce(
        brand: Brand,
        retailer: Retailer?,
        evergreenFreeShippingDisplayInfo: PromoDisplayInfo?,
        applicableMembershipBenefits: ApplicableMembershipBenefits?,
        @IsFbfBenefitsRetailer isFaireSourceEligibleRetailer: Boolean,
    ): ShippingDetails? {
        val insiderBrandBenefits = mapOf(brand.token!!.toToken<BRAND>() to applicableMembershipBenefits).filterNotNullValues()
        val isForFbfBenefits = isFaireSourceEligibleRetailer && faireFulfillmentEligibilityChecker.isFaireSourceBrand(brand)

        return shippingDetailsFactory.build(
            brand = brand,
            retailer = retailer,
            insiderBrandBenefits = insiderBrandBenefits,
            freeShippingDisplayText = evergreenFreeShippingDisplayInfo,
            isForFbfBenefits = isForFbfBenefits,
        )
    }
}
