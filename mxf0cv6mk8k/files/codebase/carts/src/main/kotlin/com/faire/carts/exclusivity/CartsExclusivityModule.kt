package com.faire.carts.exclusivity

import com.faire.core.misk.inject.KAbstractModule
import com.faire.exclusivity.CoreRadiusCalculator
import com.faire.exclusivity.ExclusivityDataLoader
import com.faire.retailers.RadiusCalculator

internal class CartsExclusivityModule : KAbstractModule() {
    override fun configure() {
        bind<ExclusivityDataLoader>().to<CartsExclusivityDataLoader>()
        bind<RadiusCalculator>().to<CoreRadiusCalculator>()
    }
}
