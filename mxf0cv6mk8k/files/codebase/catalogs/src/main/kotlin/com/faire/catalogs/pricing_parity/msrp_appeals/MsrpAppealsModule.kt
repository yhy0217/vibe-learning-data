package com.faire.catalogs.pricing_parity.msrp_appeals
import com.faire.catalogs.pricing_parity.msrp_appeals.endpoint.MsrpAppealsActionsModule
import com.faire.core.misk.inject.KAbstractModule

/** Top-level module for brand-facing MSRP appeal endpoints. */
internal object MsrpAppealsModule : KAbstractModule() {
    override fun configure() {
        install(MsrpAppealsActionsModule)
    }
}
