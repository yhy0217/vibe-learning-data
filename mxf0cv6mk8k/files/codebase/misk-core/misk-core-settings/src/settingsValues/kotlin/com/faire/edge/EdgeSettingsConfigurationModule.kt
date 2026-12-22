package com.faire.edge

import com.faire.settings.configuration.SettingConfigurationModule

internal object EdgeSettingsConfigurationModule : SettingConfigurationModule(EdgeSettings) {
    override fun configureValues() {
        setting(EdgeSettings.EDGE_EXPERIMENT_BUCKET_PREFIX) {
            productionAndStaging { singleValue { "default-" } }
        }

        setting(EdgeSettings.EU_REGION_TEARDOWN_261012) {
            staging { singleValue { true } }
            production {
                abTest(controlValue = true, treatmentValue = false) {
                    traffic = ONE_HUNDRED_PERCENT
                }
            }
        }
    }
}
