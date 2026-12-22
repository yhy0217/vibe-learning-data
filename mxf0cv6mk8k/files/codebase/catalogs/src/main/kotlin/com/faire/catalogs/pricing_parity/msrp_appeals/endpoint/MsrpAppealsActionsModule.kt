package com.faire.catalogs.pricing_parity.msrp_appeals.endpoint
import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

/** Registers brand-facing MSRP appeal HTTP endpoints with Misk. Installed from [MsrpAppealsModule]. */
internal object MsrpAppealsActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<GetMsrpAppealDetailAction>())
        install(WebActionModule.create<ListBrandMsrpAppealsAction>())
        install(WebActionModule.create<SubmitMsrpAppealAuditAction>())
    }
}
