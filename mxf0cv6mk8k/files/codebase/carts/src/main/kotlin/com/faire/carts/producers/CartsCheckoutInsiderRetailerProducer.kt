package com.faire.carts.producers

import com.faire.carts.v2.CartRetailer
import com.faire.carts.v2.checkout_summary.producers.CheckoutInsiderRetailer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Membership
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.INSIDER)
@Singleton
internal class CartsCheckoutInsiderRetailerProducer @Inject internal constructor() : Producer {
    @Produces
    fun produce(cartRetailer: CartRetailer): CheckoutInsiderRetailer {
        return CheckoutInsiderRetailer(
            benefitServiceRetailer = cartRetailer.toInsiderFreeShippingCheckerRetailer(),
            insiderMemberships = cartRetailer.insiderMemberships.filter { it.type == Membership.Type.SELECT },
        )
    }
}
