package com.faire.brand.header

import com.faire.api.InternalServerError
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.Brand
import com.faire.proto.data.Retailer
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitsFetcherBrand
import com.faire.retailers.insider.fromBrand
import com.faire.retailers.insider.fromRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class InsiderApplicableMembershipBenefitsProducer @Inject internal constructor(
    private val insiderBenefitService: CoreInsiderBenefitService,
) : Producer {
    @Produces
    fun produce(retailer: Retailer?, brand: Brand): ApplicableMembershipBenefits? {
        if (retailer == null) return null

        val insiderRetailer = CoreInsiderBenefitService.InsiderBenefitServiceRetailer.fromRetailer(retailer)
        val insiderBrand = InsiderBenefitsFetcherBrand.fromBrand(brand)

        return try {
            insiderBenefitService.getBenefitsByBrands(insiderRetailer, listOf(insiderBrand))[brand.token!!.toToken()]
        } catch (e: InternalServerError) {
            null // Do not fail to load the brand page if the retailers service falls on its face
        }
    }
}
