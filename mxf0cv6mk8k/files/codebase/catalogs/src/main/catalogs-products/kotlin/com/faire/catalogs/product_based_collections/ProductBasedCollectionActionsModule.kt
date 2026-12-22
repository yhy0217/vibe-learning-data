package com.faire.catalogs.product_based_collections

import com.faire.catalogs.product_based_collections.endpoint.ProductBasedCollectionBulkAddAction
import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal object ProductBasedCollectionActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<ProductBasedCollectionBulkAddAction>())
    }
}
