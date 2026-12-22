package com.faire.carts.producers

import com.faire.brand.promos.BrandPromoDescriptions.BrandPromoDescriptionsRetailer
import com.faire.carts.v2.CartRetailer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import jakarta.inject.Inject
import jakarta.inject.Singleton

@RunOnRequestThread
@Singleton
@TagProductArea(ProductArea.CART)
internal class BrandPromoDescriptionsRetailerProducer @Inject constructor() : Producer {
    @Produces
    fun produces(cartRetailer: CartRetailer): BrandPromoDescriptionsRetailer {
        return cartRetailer.toBrandPromoDescriptionsRetailer()
    }
}
