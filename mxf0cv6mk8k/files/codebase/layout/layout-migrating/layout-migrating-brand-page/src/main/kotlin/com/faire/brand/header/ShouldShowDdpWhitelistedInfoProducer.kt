package com.faire.brand.header

import com.faire.brand.seams.BrandPageShippingDetailsFactory
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.Brand
import com.faire.proto.data.Retailer
import com.faire.shipments.ddp.DdpBrandEligibilityChecker
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class ShouldShowDdpWhitelistedInfoProducer @Inject internal constructor(
    private val ddpBrandEligibilityChecker: DdpBrandEligibilityChecker,
    private val shippingDetailsFactory: BrandPageShippingDetailsFactory,
) : Producer {
    @Produces
    fun produce(
        brandToken: Token<BRAND>,
        brand: Brand,
        retailer: Retailer?,
        applicableMembershipBenefits: ApplicableMembershipBenefits?,
    ): Boolean {
        if (!ddpBrandEligibilityChecker.isDdpWhitelisted(brandToken)) return false

        val insiderBrandBenefits = applicableMembershipBenefits?.let { mapOf(brandToken to it) }.orEmpty()
        val shipmentDutiesStatus = shippingDetailsFactory.getShipmentDutiesStatus(
            brand = brand,
            retailer = retailer,
            insiderBrandBenefits = insiderBrandBenefits,
        )
        return BrandPageDdpWhitelistedInfoResolver.shouldShowDdpWhitelistedInfo(
            shipmentDutiesStatus = shipmentDutiesStatus,
            brand = brand,
            retailer = retailer,
        )
    }
}
