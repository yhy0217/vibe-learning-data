package com.faire.catalogs.settings

import com.faire.catalogs.settings.CatalogsSearchSetting.CATALOGS_ELASTICSEARCH_DEFAULT_QUERY_TIMEOUT
import com.faire.catalogs.settings.CatalogsSearchSetting.CATALOGS_ELASTICSEARCH_PRODUCTS_INDEX_PRIMARIES_COUNT
import com.faire.catalogs.settings.CatalogsSearchSetting.CATALOGS_ELASTICSEARCH_PRODUCTS_INDEX_REPLICAS_COUNT
import com.faire.catalogs.settings.CatalogsSearchSetting.ENABLE_CATALOGS_SEARCH_GRANULAR_TEST_ROLLOUT_260424
import com.faire.catalogs.settings.CatalogsSearchSetting.ENABLE_FIND_ELIGIBLE_SKU_FALLBACK_260610
import com.faire.catalogs.settings.CatalogsSearchSetting.ENABLE_PRODUCT_SELECTION_EXPORT_261217
import com.faire.settings.configuration.SettingConfigurationModule
import com.faire.settings.types.DurationValue

internal object CatalogsSearchSettingConfigurationModule : SettingConfigurationModule(CatalogsSearchSetting) {
    override fun configureValues() {
        setting(CATALOGS_ELASTICSEARCH_PRODUCTS_INDEX_PRIMARIES_COUNT) {
            staging { singleValue { 1 } }
            production { singleValue { 10 } }
        }

        setting(CATALOGS_ELASTICSEARCH_PRODUCTS_INDEX_REPLICAS_COUNT) {
            staging { singleValue { 0 } }
            production { singleValue { 1 } }
        }

        setting(CATALOGS_ELASTICSEARCH_DEFAULT_QUERY_TIMEOUT) {
            staging { singleValue { DurationValue.ofMillis(4000) } }
            production { singleValue { DurationValue.ofMillis(10000) } }
        }

        setting(ENABLE_CATALOGS_SEARCH_GRANULAR_TEST_ROLLOUT_260424) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }

        setting(ENABLE_FIND_ELIGIBLE_SKU_FALLBACK_260610) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(ENABLE_PRODUCT_SELECTION_EXPORT_261217) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }
    }
}
