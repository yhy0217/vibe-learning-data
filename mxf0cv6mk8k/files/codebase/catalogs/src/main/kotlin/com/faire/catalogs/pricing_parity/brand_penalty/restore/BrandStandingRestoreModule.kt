package com.faire.catalogs.pricing_parity.brand_penalty.restore

import com.faire.catalogs.pricing_parity.brand_penalty.endpoint.RestoreBrandStandingAction
import com.faire.catalogs.pricing_parity.brand_penalty.restore.service.MsrpOutstandingViolationChecker
import com.faire.catalogs.pricing_parity.brand_penalty.restore.service.OutstandingViolationChecker
import com.faire.catalogs.pricing_parity.brand_penalty.restore.service.WspOutstandingViolationChecker
import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal object BrandStandingRestoreModule : KAbstractModule() {
    override fun configure() {
        multibind<OutstandingViolationChecker>().to<MsrpOutstandingViolationChecker>()
        multibind<OutstandingViolationChecker>().to<WspOutstandingViolationChecker>()
        install(WebActionModule.create<RestoreBrandStandingAction>())
    }
}
