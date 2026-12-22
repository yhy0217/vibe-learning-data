package com.faire.shipping.users

import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.assistedinject.FactoryModuleBuilder

internal object ShippingUserTesterModule : KAbstractModule() {
    override fun configure() {
        install(FactoryModuleBuilder().build(BrandUserTester.AssistedFactory::class.java))
    }
}
