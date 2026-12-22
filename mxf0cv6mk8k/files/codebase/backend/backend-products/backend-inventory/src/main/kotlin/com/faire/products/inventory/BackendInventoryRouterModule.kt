// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory

import com.faire.core.misk.inject.KAbstractModule

object BackendInventoryRouterModule : KAbstractModule() {
    override fun configure() {
        bind<BackendInventoryServiceRouter>().to<LocationInventoryDataReader>()
        bind<BackendCombinedInventoryQuantityReader>().to<RealBackendCombinedInventoryQuantityReader>()
        install(OrderInventoryWriteLocationModule)
    }
}
