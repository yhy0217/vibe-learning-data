package com.faire.catalogs.settings

import com.faire.catalogs.settings.FalseOosNudgeSetting
import com.faire.catalogs.settings.FalseOosNudgeSetting.FALSE_OOS_NUDGE_XP_260325
import com.faire.settings.configuration.SettingConfigurationModule

internal object FalseOosNudgeSettingConfigurationModule : SettingConfigurationModule(FalseOosNudgeSetting) {
    override fun configureValues() {
        setting(FALSE_OOS_NUDGE_XP_260325) {
            staging {
                singleValue { true }
            }
            production {
                abTest(treatmentValue = true, controlValue = false) {
                    traffic = ONE_HUNDRED_PERCENT
                }
            }
        }
    }
}
