package com.faire.catalogs.pricing_parity.brand_admin.endpoint

import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal object PricingParityBrandAdminActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<GetPricingParityBrandSummaryAction>())
        install(WebActionModule.create<ListBrandPricingIssueCyclesAction>())
        install(WebActionModule.create<GetBrandPricingIssueCycleAction>())
        install(WebActionModule.create<ListCycleIssuesAction>())
    }
}
