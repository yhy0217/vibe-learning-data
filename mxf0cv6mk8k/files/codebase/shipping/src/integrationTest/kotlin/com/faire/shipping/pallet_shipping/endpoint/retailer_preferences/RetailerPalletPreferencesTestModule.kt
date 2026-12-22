package com.faire.shipping.pallet_shipping.endpoint.retailer_preferences

import com.faire.core.session.TestSessionDataProviderModule
import com.faire.core.session.TestSessionDataProviderType
import com.faire.misk.authentication.FaireAuthModule
import com.faire.shipping.TestShippingAppModule
import com.google.inject.util.Modules
import misk.inject.ReusableTestModule

internal class RetailerPalletPreferencesTestModule : ReusableTestModule() {
    override fun configure() {
        install(
            Modules.override(TestShippingAppModule()).with(
                FaireAuthModule(),
                TestSessionDataProviderModule(type = TestSessionDataProviderType.GLOBAL),
            ),
        )
    }
}
