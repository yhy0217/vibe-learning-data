package com.faire.misk.validation

import com.faire.misk.validation.InputValidationRolloutSettings.INPUT_VALIDATION_MONITOR_ONLY
import com.faire.misk.validation.InputValidationRolloutSettings.INPUT_VALIDATION_MONITOR_ONLY_REQUEST_MESSAGES
import com.faire.settings.configuration.SettingConfigurationModule

internal object InputValidationRolloutSettingsConfigurationModule :
    SettingConfigurationModule(InputValidationRolloutSettings) {
    override fun configureValues() {
        setting(INPUT_VALIDATION_MONITOR_ONLY) {
            productionAndStaging {
                segments {
                    serviceAudience(
                        audienceName = "retailers",
                        services = services("retailers"),
                        containerTypes = allContainerTypes(),
                        regions = allRegions(),
                    ) {
                        directValue { true }
                    }
                    // TODO(SEC-415): switch catalogs to enforcing once the MONITOR_ONLY validation logs are clean.
                    serviceAudience(
                        audienceName = "catalogs",
                        services = services("catalogs"),
                        containerTypes = allContainerTypes(),
                        regions = allRegions(),
                    ) {
                        directValue { true }
                    }
                    default { directValue { false } }
                }
            }
        }
        setting(INPUT_VALIDATION_MONITOR_ONLY_REQUEST_MESSAGES) {
            staging { singleValue { setOf() } }
            production { singleValue { setOf() } }
        }
    }
}
