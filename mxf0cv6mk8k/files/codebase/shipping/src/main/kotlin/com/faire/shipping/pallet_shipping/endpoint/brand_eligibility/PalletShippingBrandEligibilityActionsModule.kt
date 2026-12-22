package com.faire.shipping.pallet_shipping.endpoint.brand_eligibility

import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal object PalletShippingBrandEligibilityActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<GetPalletShippingBrandEligibilityRPCAction>())
        install(WebActionModule.create<PalletShippingBrandEligibilityAdminAction>())
    }
}
