package com.faire.catalogs.settings

import com.faire.catalogs.settings.PreorderSettings.DISABLE_PREORDER_DRAFT_ORDER_VALIDATION_260610
import com.faire.settings.configuration.SettingConfigurationModule

internal object PreorderSettingsModule : SettingConfigurationModule(PreorderSettings) {
    override fun configureValues() {
        setting(DISABLE_PREORDER_DRAFT_ORDER_VALIDATION_260610) {
            staging {
                segments {
                    testSegment("override-disabled") { directValue { false } }
                    default { directValue { true } }
                }
            }
            production {
                segments {
                    testSegment("override-enabled") { directValue { true } }
                    default { directValue { true } }
                }
            }
        }
    }
}
