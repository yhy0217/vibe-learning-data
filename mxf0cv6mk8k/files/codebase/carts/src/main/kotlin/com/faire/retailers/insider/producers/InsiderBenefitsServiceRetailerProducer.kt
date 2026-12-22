package com.faire.retailers.insider.producers

import com.faire.carts.v2.CartRetailer
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitServiceRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class InsiderBenefitsServiceRetailerProducer @Inject constructor() : Producer {
    @Produces
    fun produces(cartRetailer: CartRetailer): InsiderBenefitServiceRetailer? {
        return cartRetailer.toInsiderFreeShippingCheckerRetailer()
    }
}
