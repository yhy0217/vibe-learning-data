package com.faire.layout_compiler.product_tiles.adapters

import com.faire.layout.retailers.toInsiderFreeShippingCheckerRetailer
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.layout.LayoutRetailer
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitServiceRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Convert retailer to InsiderBenefitServiceRetailer.
 */
@Singleton
@RunOnRequestThread
class InsiderBenefitServiceRetailerProducer @Inject constructor() : Producer {
    @Produces
    fun produces(layoutRetailer: LayoutRetailer?): InsiderBenefitServiceRetailer? {
        return layoutRetailer?.toInsiderFreeShippingCheckerRetailer()
    }
}
