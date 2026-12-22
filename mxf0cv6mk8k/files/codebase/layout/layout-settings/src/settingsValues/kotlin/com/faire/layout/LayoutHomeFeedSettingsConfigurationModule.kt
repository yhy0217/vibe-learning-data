package com.faire.layout

import com.faire.layout.LayoutHomeFeedSettings.HOMEPAGE_RECENTLY_VIEWED_LAST_K_VISIT_XP_261022
import com.faire.proto.client.ClientVersion
import com.faire.proto.settings.AudienceCriteria.UserType.RETAILER
import com.faire.proto.settings.SettingConfiguration.TerminationReason.EXPERIMENT_CONCLUDED_TREATMENT
import com.faire.proto.settings.SettingConfiguration.TerminationReason.EXPERIMENT_SUSPENDED
import com.faire.settings.configuration.SettingConfigurationModule

internal object LayoutHomeFeedSettingsConfigurationModule : SettingConfigurationModule(LayoutHomeFeedSettings) {
    override fun configureValues() {
        setting(HOMEPAGE_RECENTLY_VIEWED_LAST_K_VISIT_XP_261022) {
            staging { singleValue { false } }
            production {
                segments {
                    testSegment("override") { directValue { true } }
                    audience("logged-in retailers") {
                        active = false
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                webClient { },
                                androidClient { app = ClientVersion.App.RETAILER },
                                iOSClient { app = ClientVersion.App.RETAILER },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                            treatmentRatio = FIFTY_PERCENT
                            ending = EXPERIMENT_SUSPENDED
                        }
                    }
                    audience("logged-in retailers relaunch") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                webClient { },
                                androidClient { app = ClientVersion.App.RETAILER },
                                iOSClient { app = ClientVersion.App.RETAILER },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ONE_HUNDRED_PERCENT
                            treatmentRatio = ONE_HUNDRED_PERCENT
                            ending = EXPERIMENT_CONCLUDED_TREATMENT
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(LayoutHomeFeedSettings.HOMEFEED_FPS_PAGE_SIZE) {
            staging {
                segments {
                    audience(name = "Android") {
                        criteria {
                            clients = mutableListOf(
                                androidClient {},
                            )
                        }
                        directValue { 12L }
                    }
                    audience(name = "iOS") {
                        criteria {
                            clients = mutableListOf(
                                iOSClient {},
                            )
                        }
                        directValue { 12L }
                    }
                    audience(name = "Web") {
                        criteria {
                            clients = mutableListOf(
                                webClient {},
                            )
                        }
                        directValue { 30L }
                    }
                    default { directValue { 10L } }
                }
            }
            production {
                segments {
                    audience(name = "Android") {
                        criteria {
                            clients = mutableListOf(
                                androidClient {},
                            )
                        }
                        directValue { 12L }
                    }
                    audience(name = "iOS") {
                        criteria {
                            clients = mutableListOf(
                                iOSClient {},
                            )
                        }
                        directValue { 12L }
                    }
                    audience(name = "Web") {
                        criteria {
                            clients = mutableListOf(
                                webClient {},
                            )
                        }
                        directValue { 30L }
                    }
                    default { directValue { 10L } }
                }
            }
        }

        setting(LayoutHomeFeedSettings.HOMEPAGE_REFRESH_OLD_RETAILER_GENERATION_CAP) {
            staging { singleValue { 1_000 } } // prevent refreshing too many retailers on staging
            production { singleValue { 300_000 } }
        }
    }
}
