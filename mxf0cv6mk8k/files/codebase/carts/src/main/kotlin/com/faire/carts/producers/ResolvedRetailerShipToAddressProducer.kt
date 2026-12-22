package com.faire.carts.producers

import com.faire.carts.v2.CartRetailer
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.shipments.data.ShippingCostAddressData
import jakarta.inject.Inject
import jakarta.inject.Singleton

@JvmInline
internal value class ResolvedRetailerShipToAddress(val value: ShippingCostAddressData?)

@Singleton
@Dependency(RetailerShipToAddressProducer::class)
internal class ResolvedRetailerShipToAddressProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        cartRetailer: CartRetailer,
        retailerShipToAddress: Result<RetailerShipToAddress>,
    ): ResolvedRetailerShipToAddress {
        return ResolvedRetailerShipToAddress(
            retailerShipToAddress.getOrElse { RetailerShipToAddress(cartRetailer.bestLocation) }.value,
        )
    }
}
