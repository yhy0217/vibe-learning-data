package com.faire.brand.promos.producers

import com.faire.brand.promos.BrandPromoCollectionFilteringServiceRetailer
import com.faire.carts.v2.CartRetailer
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandPromoCollectionFilteringServiceRetailerProducer @Inject internal constructor() : Producer {
    @Produces
    fun produces(cartRetailer: CartRetailer): BrandPromoCollectionFilteringServiceRetailer? {
        return cartRetailer.toBrandPromoCollectionFilteringServiceRetailer()
    }
}
