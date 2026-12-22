package com.faire.brand.header

import com.faire.brand.header.producer_qualifiers.IsFbfBenefitsRetailer
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class DisplayedBrandMinimumProducer @Inject internal constructor(
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
) : Producer {
    @Produces
    fun produce(
        brand: Brand,
        effectiveBrandMinimum: FaireMoney,
        @IsFbfBenefitsRetailer isFaireSourceEligibleRetailer: Boolean,
    ): FaireMoney? {
        if (isFaireSourceEligibleRetailer && faireFulfillmentEligibilityChecker.isFaireSourceBrand(brand)) return null

        return effectiveBrandMinimum
    }
}
