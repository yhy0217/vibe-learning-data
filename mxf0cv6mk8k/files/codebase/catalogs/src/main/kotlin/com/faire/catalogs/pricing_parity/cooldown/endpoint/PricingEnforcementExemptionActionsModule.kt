package com.faire.catalogs.pricing_parity.cooldown.endpoint

import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal object PricingEnforcementExemptionActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<PricingEnforcementExemptionsAction>())
    }
}
