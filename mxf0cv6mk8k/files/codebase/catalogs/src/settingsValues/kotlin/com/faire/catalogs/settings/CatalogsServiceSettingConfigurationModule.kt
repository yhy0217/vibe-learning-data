package com.faire.catalogs.settings

import com.faire.catalogs.settings.CatalogsServiceSetting.CATALOGS_OWNING_BRANDS_QUERY_CHUNK_SIZE
import com.faire.catalogs.settings.CatalogsServiceSetting.CATALOGS_PRODUCT_EVENT_CONSUMER_BATCH_SIZE
import com.faire.catalogs.settings.CatalogsServiceSetting.CATALOGS_REDIS_INVENTORY_CACHE_TTL
import com.faire.catalogs.settings.CatalogsServiceSetting.CATALOGS_SERVICE_REPLICATION_PAUSE_TTL
import com.faire.persistence.ReadSession
import com.faire.settings.configuration.SettingConfigurationModule
import com.faire.settings.types.DurationValue

internal object CatalogsServiceSettingConfigurationModule : SettingConfigurationModule(CatalogsServiceSetting) {
    override fun configureValues() {
        setting(CATALOGS_SERVICE_REPLICATION_PAUSE_TTL) {
            staging { singleValue { DurationValue.ofMinutes(3) } }
            production { singleValue { DurationValue.ofMinutes(3) } }
        }

        setting(CATALOGS_REDIS_INVENTORY_CACHE_TTL) {
            staging { singleValue { DurationValue.ofHours(30) } }
            production { singleValue { DurationValue.ofHours(30) } }
        }

        setting(CATALOGS_PRODUCT_EVENT_CONSUMER_BATCH_SIZE) {
            staging { singleValue { 50 } }
            production { singleValue { 50 } }
        }

        setting(CATALOGS_OWNING_BRANDS_QUERY_CHUNK_SIZE) {
            productionAndStaging { singleValue { ReadSession.BATCH_FETCH_CHUNK_SIZE } }
        }
    }
}
