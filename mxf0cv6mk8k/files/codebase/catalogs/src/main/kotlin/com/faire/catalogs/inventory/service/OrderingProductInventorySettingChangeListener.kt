package com.faire.catalogs.inventory.service

import com.faire.catalogs.settings.CatalogsServiceSetting
import com.faire.products.inventory.OrderingProductInventoryCache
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
        if (setting == CatalogsServiceSetting.CATALOGS_REDIS_INVENTORY_CACHE_TTL) {
            orderingProductInventoryCache.setCacheTTL((newValue as DurationValue).duration)
        }
    }
}
