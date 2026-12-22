package com.faire.layout_compiler.product_tiles.adapters

import com.faire.brand.promos.BrandPromoDescriptions.BrandPromoDescriptionsRetailer
import com.faire.brand.promos.fromLayoutRetailer
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.layout.LayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Convert retailer to BrandPromoDescriptionsRetailer for BrandPromoDescriptions calculation.
 */
@Singleton
@RunOnRequestThread
class BrandPromoDescriptionsRetailerProducer @Inject constructor() : Producer {
    @Produces
    fun produce(layoutRetailer: LayoutRetailer?): BrandPromoDescriptionsRetailer? {
        return layoutRetailer?.let { BrandPromoDescriptionsRetailer.Companion.fromLayoutRetailer(it) }
    }
}
