package com.faire.catalogs.products.delisting

import com.faire.catalogs.products.delisting.endpoint.GetDelistedProductsAction
import com.faire.catalogs.products.delisting.endpoint.GetDelistedProductsCountAction
import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal object ProductDelistingModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<GetDelistedProductsAction>())
        install(WebActionModule.create<GetDelistedProductsCountAction>())
    }
}
