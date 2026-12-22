package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.v2.CartRetailer
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class IsEligibleForInsiderTrackingProducer @Inject constructor() : Producer {
    @Produces
    fun produce(
        cartRetailer: CartRetailer,
        validatedGetCartRequest: ValidatedGetCartRequest,
    ): Boolean {
        if (validatedGetCartRequest.isSideCart) return false

        return cartRetailer.toInsiderFreeShippingCheckerRetailer().hasActiveMembership()
    }
}
