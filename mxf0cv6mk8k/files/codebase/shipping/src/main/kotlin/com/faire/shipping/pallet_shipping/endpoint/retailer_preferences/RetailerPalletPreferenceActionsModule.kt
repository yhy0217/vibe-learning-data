package com.faire.shipping.pallet_shipping.endpoint.retailer_preferences

import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal object RetailerPalletPreferenceActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<RetailerPalletPreferencesAction>())
        install(WebActionModule.create<GetRetailerPalletPreferenceRPCAction>())
    }
}
