package com.faire.catalogs.post_transaction_work.settings

import com.faire.catalogs.post_transaction_work.settings.CatalogsPostTransactionWorkSetting.CATALOGS_PTW_KAFKA_CANARY_CADENCE
import com.faire.catalogs.post_transaction_work.settings.CatalogsPostTransactionWorkSetting.CATALOGS_PTW_KAFKA_SHADOW_ENABLED
import com.faire.settings.configuration.SettingConfigurationModule
import com.faire.settings.types.DurationValue

internal object CatalogsPostTransactionWorkSettingConfigurationModule :
    SettingConfigurationModule(CatalogsPostTransactionWorkSetting) {
    override fun configureValues() {
        setting(CATALOGS_PTW_KAFKA_SHADOW_ENABLED) {
            productionAndStaging { singleValue { false } }
            prerelease { singleValue { false } }
        }

        setting(CATALOGS_PTW_KAFKA_CANARY_CADENCE) {
            productionAndStaging { singleValue { DurationValue.ofSeconds(5) } }
            prerelease { singleValue { DurationValue.ofSeconds(5) } }
        }
    }
}
