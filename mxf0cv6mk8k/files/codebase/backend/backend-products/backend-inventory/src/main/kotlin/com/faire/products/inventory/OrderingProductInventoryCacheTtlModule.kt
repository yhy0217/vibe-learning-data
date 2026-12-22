// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory

import com.faire.core.misk.inject.KAbstractModule
import com.faire.settings.Settings
import com.google.inject.Provides
import jakarta.inject.Singleton

object OrderingProductInventoryCacheTtlModule : KAbstractModule() {
    @Provides
    @Singleton
    @OrderingProductInventoryCacheTtl
    internal fun provideOrderingProductInventoryCacheTtl(
        settings: Settings,
    ): Long {
        return settings.get(OrderingProductInventorySetting.REDIS_INVENTORY_CACHE_TTL).duration.toMillis()
    }
}
