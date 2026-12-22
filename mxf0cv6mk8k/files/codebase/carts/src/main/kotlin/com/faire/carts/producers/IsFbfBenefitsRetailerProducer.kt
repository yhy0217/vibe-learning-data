package com.faire.carts.producers

import com.faire.carts.v2.CartRetailer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class IsFbfBenefitsRetailerProducer @Inject constructor(
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
) : Producer {
    @Produces
    fun produces(cartRetailer: CartRetailer): Boolean {
        return faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(
            retailerToken = cartRetailer.token,
        )
    }
}
