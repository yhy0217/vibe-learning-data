package com.faire.vendor.usps

import com.faire.core.misk.inject.KAbstractModule

/**
 * Wires the USPS vendor integration into the shipping service.
 *
 * Currently a thin pass-through that installs [UspsModule]. Service-specific bindings
 * (e.g. shipping-domain address validators that adapt [com.faire.vendor.usps.addresses.UspsAddressesClient])
 * will be added here as consumers come online.
 */
internal object ShippingUspsModule : KAbstractModule() {
    override fun configure() {
        install(UspsModule)
    }
}
