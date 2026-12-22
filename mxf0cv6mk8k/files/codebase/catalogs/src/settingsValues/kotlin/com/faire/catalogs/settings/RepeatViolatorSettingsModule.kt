package com.faire.catalogs.settings

import com.faire.catalogs.settings.RepeatViolatorSettings.REPEAT_VIOLATOR_PENALTY_ENABLED_261201
import com.faire.catalogs.settings.RepeatViolatorSettings.REPEAT_VIOLATOR_STRIKES_COUNT_FROM
import com.faire.settings.configuration.SettingConfigurationModule

private const val PLACEHOLDER_LAUNCH_DATE_2026_12_15_UTC_EPOCH_MILLIS = 1_797_292_800_000L

internal object RepeatViolatorSettingsModule : SettingConfigurationModule(RepeatViolatorSettings) {
    override fun configureValues() {
        setting(REPEAT_VIOLATOR_STRIKES_COUNT_FROM) {
            staging { singleValue { 0L } }
            production { singleValue { PLACEHOLDER_LAUNCH_DATE_2026_12_15_UTC_EPOCH_MILLIS } }
        }

        setting(REPEAT_VIOLATOR_PENALTY_ENABLED_261201) {
            staging {
                segments {
                    testSegment("repeat-violator-test-brands") {
                        directValue = true
                    }
                    default {
                        directValue = false
                    }
                }
            }
            production { singleValue { true } }
        }
    }
}
