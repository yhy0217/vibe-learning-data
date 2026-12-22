package com.faire.brand.header

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Retailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.FAIRE_SOURCE)
class IsFbfBenefitsRetailerProducer @Inject internal constructor(
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
) : Producer {
    @Produces
    fun produce(retailer: Retailer?): Boolean {
        if (retailer == null) return false

        return faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(retailer)
    }
}
