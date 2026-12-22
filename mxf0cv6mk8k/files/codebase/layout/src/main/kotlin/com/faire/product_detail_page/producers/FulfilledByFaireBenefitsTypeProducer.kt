package com.faire.product_detail_page.producers

import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.proto.data.FulfilledByFaireBenefitsType
import com.faire.proto.data.Retailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class FulfilledByFaireBenefitsTypeProducer @Inject constructor(
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
) : Producer {
    @Produces
    fun produces(
        brand: Brand,
        retailer: Retailer?,
    ): FulfilledByFaireBenefitsType? {
        if (retailer == null) return null

        val fulfilledByFaireStatus = brand.fulfilledByFaireStatus ?: return null
        val fbfBenefitsType = faireFulfillmentEligibilityChecker
            .getFbfBenefitsTypeFromStatusType(fulfilledByFaireStatus)
        if (fbfBenefitsType != FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS) {
            return null
        }

        if (!faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(retailer)) {
            return null
        }
        return fbfBenefitsType
    }
}
