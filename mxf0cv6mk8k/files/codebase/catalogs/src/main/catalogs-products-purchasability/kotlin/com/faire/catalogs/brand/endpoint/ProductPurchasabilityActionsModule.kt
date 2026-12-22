package com.faire.catalogs.brand.endpoint

import com.faire.catalogs.brand.endpoint.GetBackInStockSubscribedUsersCountAction
import com.faire.catalogs.brand.endpoint.GetRecentlyOosProductOptionsAction
import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

object ProductPurchasabilityActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<GetBackInStockSubscribedUsersCountAction>())
        install(WebActionModule.create<GetRecentlyOosProductOptionsAction>())
    }
}
