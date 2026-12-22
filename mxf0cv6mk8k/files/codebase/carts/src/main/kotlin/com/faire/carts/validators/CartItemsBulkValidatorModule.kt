package com.faire.carts.validators

import com.faire.core.misk.inject.KAbstractModule

object CartItemsBulkValidatorModule : KAbstractModule() {
    override fun configure() {
        bindSet<CartItemsBulkValidator> {
            to<StalePriceCartItemsBulkValidator>()
            to<StaleOpenSizingMOQCartItemsBulkValidator>()
            to<RetailerRegionValidator>()
            to<ProductGeoAvailabilityValidator>()
            to<StaleMOQCartItemValidator>()
            to<StaleUnitMultiplierCartItemValidator>()
            to<PreorderDisallowedCartItemValidator>()
            to<CategoryRestrictionsCartItemsBulkValidator>()
            to<FreeDisplayCartItemsBulkValidator>()
        }
    }
}
