package com.faire.carts.validators

import com.faire.core.misk.inject.KAbstractModule

object CartItemValidatorModule : KAbstractModule() {
    override fun configure() {
        bindSet<CartItemValidator> {
            to<StaleTesterCartItemValidator>()
            to<StaleTesterPriceCartItemValidator>()
            to<DeactivatedItemCartItemValidator>()
            to<OutOfStockCartItemValidator>()
            to<InsufficientStockCartItemValidator>()
            to<MissingRequiredCustomizationCartItemValidator>()
            to<StaleCustomizationValueCartItemValidator>()
            to<InactiveCustomizationCartItemValidator>()
            to<AlcoholRestrictedRegionValidator>()
        }
    }
}
