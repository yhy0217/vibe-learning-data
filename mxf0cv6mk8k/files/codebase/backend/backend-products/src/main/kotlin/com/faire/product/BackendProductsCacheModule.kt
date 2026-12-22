// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.multibindings.OptionalBinder

object BackendProductsCacheModule : KAbstractModule() {
    override fun configure() {
        install(CoreProductsModule)
        install(BackendProductOwnershipCheckerDataLoaderModule)
        OptionalBinder.newOptionalBinder(binder(), BackendDynamoLocalizedProductLoader::class.java)
        bind<DelegateCacheProductsCache.DelegateCacheLoader>().to<BackendWireCacheBackedProductsCacheDelegateCacheLoader>()
    }
}
