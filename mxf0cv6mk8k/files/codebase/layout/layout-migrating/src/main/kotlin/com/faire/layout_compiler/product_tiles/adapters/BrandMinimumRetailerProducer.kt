package com.faire.layout_compiler.product_tiles.adapters

import com.faire.brand.BrandMinimums.BrandMinimumsRetailer
import com.faire.brand.fromRetailer
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.layout.LayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Convert retailer to BrandMinimumsRetailer for BrandMinimums calculation.
 */
@Singleton
@RunOnRequestThread
class BrandMinimumRetailerProducer @Inject constructor() : Producer {
    @Produces
    fun produces(layoutRetailer: LayoutRetailer?): BrandMinimumsRetailer? {
        return layoutRetailer?.let { retailer -> BrandMinimumsRetailer.fromRetailer(retailer) }
    }
}
