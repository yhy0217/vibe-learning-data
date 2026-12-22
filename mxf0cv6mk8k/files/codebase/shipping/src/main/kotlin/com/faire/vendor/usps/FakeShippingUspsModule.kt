package com.faire.vendor.usps

import com.faire.core.misk.inject.KAbstractModule

/**
 * Fake counterpart to [ShippingUspsModule] that installs the fake USPS module instead of the
 * real one. Installed in dev/sandbox containers and from `*TestRule.Builder().extraModules(...)`
 * when the shipping integration test needs USPS bindings.
 */
object FakeShippingUspsModule : KAbstractModule() {
    override fun configure() {
        install(FakeUspsModule)
    }
}
