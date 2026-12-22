package com.faire.catalogs.pricing_parity.brand_appeals

import com.faire.catalogs.pricing_parity.brand_appeals.endpoint.GetLatestMsrpAppealDecisionAction
import com.faire.catalogs.pricing_parity.brand_appeals.endpoint.GetLatestWholesaleAppealDecisionAction
import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

/** Registers the brand-facing endpoints that read the brand's latest pricing appeal decision. */
internal object BrandAppealsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<GetLatestMsrpAppealDecisionAction>())
        install(WebActionModule.create<GetLatestWholesaleAppealDecisionAction>())
    }
}
