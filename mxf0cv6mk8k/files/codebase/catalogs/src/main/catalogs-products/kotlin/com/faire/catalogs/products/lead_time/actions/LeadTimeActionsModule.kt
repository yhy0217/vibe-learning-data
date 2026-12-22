package com.faire.catalogs.products.lead_time.actions

import com.faire.catalogs.products.lead_time.endpoint.GetProductLeadTimesAction
import com.faire.catalogs.products.lead_time.endpoint.UpdateProductLeadTimeAction
import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal object LeadTimeActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<GetProductLeadTimesAction>())
        install(WebActionModule.create<UpdateProductLeadTimeAction>())
    }
}
