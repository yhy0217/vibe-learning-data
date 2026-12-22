package com.faire.catalogs.pricing_parity.issue_cycle.endpoint

import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal object WspCycleActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<WspCycleRPCAction>())
    }
}
