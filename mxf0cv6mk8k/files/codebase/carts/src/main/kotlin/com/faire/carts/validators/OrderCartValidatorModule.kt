package com.faire.carts.validators

import com.faire.carts.OrderCartValidator
import com.faire.core.misk.inject.KAbstractModule

object OrderCartValidatorModule : KAbstractModule() {
    override fun configure() {
        newMultibinder<OrderCartValidator>().apply {
            addBinding().to<StaleItemsOrderCartValidator>()
            addBinding().to<PrepacksOrderCartValidator>()
            addBinding().to<ProductQuantitiesOrderCartValidator>()
            addBinding().to<ProductCustomizationsOrderCartValidator>()
        }
    }
}
