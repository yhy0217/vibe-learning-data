package com.faire.layout

import com.faire.layout.LayoutCriticalRestocksSettings.HOMEPAGE_CRITICAL_RESTOCKS_CONFIG
import com.faire.layout.LayoutCriticalRestocksSettings.HOMEPAGE_CRITICAL_RESTOCKS_DLV2_RANKING_261201
import com.faire.layout.LayoutCriticalRestocksSettings.HOMEPAGE_CRITICAL_RESTOCKS_ENABLED_261014
import com.faire.settings.configuration.SettingConfigurationModule
import com.faire.settings.dsl.RolloutPattern
import com.faire.settings.dsl.partialBooleanRollout

internal object LayoutCriticalRestocksSettingsConfigurationModule : SettingConfigurationModule(LayoutCriticalRestocksSettings) {
    override fun configureValues() {
        setting(HOMEPAGE_CRITICAL_RESTOCKS_ENABLED_261014) {
            staging { singleValue { true } }
            production {
                segments {
                    testSegment("override") { directValue { true } }
                    default {
                        partialBooleanRollout {
                            traffic = ONE_HUNDRED_PERCENT
                            rolloutStrategy(RolloutPattern.GRANULAR)
                        }
                    }
                }
            }
        }

        setting(HOMEPAGE_CRITICAL_RESTOCKS_DLV2_RANKING_261201) {
            staging { singleValue { true } }
            production {
                segments {
                    testSegment("override") { directValue { true } }
                    default {
                        partialBooleanRollout {
                            traffic = ONE_HUNDRED_PERCENT
                            rolloutStrategy(RolloutPattern.STANDARD)
                        }
                    }
                }
            }
        }

        setting(HOMEPAGE_CRITICAL_RESTOCKS_CONFIG) {
            staging { singleValue { CriticalRestocksThresholds(recentOrderExclusionHours = 0).toConfig() } }
            production { singleValue { CriticalRestocksThresholds(dlv2ScoreCacheTtlMinutes = 1440).toConfig() } }
        }
    }
}
