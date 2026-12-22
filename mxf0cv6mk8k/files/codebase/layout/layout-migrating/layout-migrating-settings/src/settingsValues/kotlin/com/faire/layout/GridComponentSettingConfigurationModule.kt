package com.faire.layout

import com.faire.layout.GridComponentSetting.ENABLE_NEW_GRID_COMPONENTS_260723
import com.faire.layout.GridComponentSetting.ENABLE_TILE_GRID_COMPONENT_260821
import com.faire.proto.client.ClientVersion
import com.faire.proto.data.Version
import com.faire.settings.configuration.SettingConfigurationModule
import com.faire.settings.dsl.RolloutPattern
import com.faire.settings.dsl.partialBooleanRollout

internal object GridComponentSettingConfigurationModule : SettingConfigurationModule(GridComponentSetting) {
    override fun configureValues() {
        setting(ENABLE_NEW_GRID_COMPONENTS_260723) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(ENABLE_TILE_GRID_COMPONENT_260821) {
            staging { singleValue { true } }
            production {
                segments {
                    android(app = ClientVersion.App.RETAILER, minimum = Version(major = 26, minor = 44, patch = 0)) {
                        partialBooleanRollout {
                            traffic = ONE_HUNDRED_PERCENT
                            rolloutStrategy(RolloutPattern.STANDARD)
                        }
                    }
                    default { directValue { false } }
                }
            }
        }
    }
}
