// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory

import com.faire.settings.ServiceSettingChangeListener
import com.faire.settings.definitions.ServiceSetting
import com.faire.settings.types.DurationValue
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class OrderingProductInventorySettingChangeListener @Inject internal constructor(
    private val orderingProductInventoryCache: OrderingProductInventoryCache,
) : ServiceSettingChangeListener {
    override fun <V> valueChanged(setting: ServiceSetting<V>, oldValue: V, newValue: V) {
        if (setting == OrderingProductInventorySetting.REDIS_INVENTORY_CACHE_TTL) {
            orderingProductInventoryCache.setCacheTTL((newValue as DurationValue).duration)
        }
    }
}
