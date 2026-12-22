package com.faire.catalogs.inventory.endpoint

import com.faire.catalogs.inventory.service.AvailableUnitsChangeCacheInvalidationListener
import com.faire.catalogs.inventory.service.OrderingProductInventorySettingChangeListener
import com.faire.catalogs.settings.CatalogsServiceSetting
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.HibernateModule
import com.faire.products.inventory.OrderingProductInventoryCacheTtl
import com.faire.settings.Settings
import com.faire.settings.bindServiceSettingChangeListener
import com.google.inject.Provides
import jakarta.inject.Singleton
import org.hibernate.event.spi.EventType

internal object CatalogsInventoryFetcherModule : KAbstractModule() {
    override fun configure() {
        install(object : HibernateModule() {
            override fun configureHibernate() {
                bindListener<AvailableUnitsChangeCacheInvalidationListener>(
                    EventType.POST_INSERT,
                    EventType.POST_UPDATE,
                )
            }
        })

        binder().bindServiceSettingChangeListener(CatalogsServiceSetting.CATALOGS_REDIS_INVENTORY_CACHE_TTL)
            .to<OrderingProductInventorySettingChangeListener>()
    }

    @Provides
    @Singleton
    @OrderingProductInventoryCacheTtl
    internal fun provideOrderingProductInventoryCacheTtl(
        settings: Settings,
    ): Long {
        return settings.get(CatalogsServiceSetting.CATALOGS_REDIS_INVENTORY_CACHE_TTL).duration.toMillis()
    }
}
