package com.faire.layout

import com.faire.layout.CatNavLayoutSetting.CATNAV_INFINITE_SCROLL_WEB_261014
import com.faire.layout.CatNavLayoutSetting.CATNAV_REDESIGN_XP_261120
import com.faire.layout.CatNavLayoutSetting.CONDENSED_TILES_ON_MOBILE_CAT_NAV_261109
import com.faire.layout.CatNavLayoutSetting.SCROLL_AWAY_FILTER_BAR_MOBILE_261201
import com.faire.proto.client.ClientVersion.App
import com.faire.proto.data.Version
import com.faire.proto.settings.AudienceCriteria.UserType.RETAILER
import com.faire.settings.configuration.SettingConfigurationModule
import com.faire.settings.dsl.RolloutPattern

internal object CatNavLayoutSettingConfigurationModule : SettingConfigurationModule(CatNavLayoutSetting) {
    override fun configureValues() {
        setting(CATNAV_INFINITE_SCROLL_WEB_261014) {
            staging {
                singleValue { true }
            }
            production {
                segments {
                    audience("Retailer web") {
                        criteria {
                            userType = RETAILER
                            webClient {}
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ONE_HUNDRED_PERCENT
                            rolloutStrategy(RolloutPattern.STANDARD)
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(CONDENSED_TILES_ON_MOBILE_CAT_NAV_261109) {
            staging {
                segments {
                    testSegment("test") { directValue { true } }
                    audience("mobile app retailers") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                androidClient {
                                    app = App.RETAILER
                                },
                                iOSClient {
                                    app = App.RETAILER
                                },
                            )
                        }
                        directValue { true }
                    }
                    default { directValue { false } }
                }
            }
            production {
                segments {
                    testSegment("test") { directValue { true } }
                    audience("mobile app retailers") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                androidClient {
                                    app = App.RETAILER
                                },
                                iOSClient {
                                    app = App.RETAILER
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ONE_HUNDRED_PERCENT
                            rolloutStrategy(RolloutPattern.STANDARD)
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(CATNAV_REDESIGN_XP_261120) {
            staging { singleValue { true } }
            production {
                segments {
                    testSegment("treatment") { directValue { true } }
                    testSegment("control") { directValue { false } }
                    audience("Faire Funds retailers") {
                        criteria {
                            userType = RETAILER
                            isFaireFundsUser = true
                            webClient {}
                        }
                        directValue { true }
                    }
                    audience("Retailer web") {
                        criteria {
                            userType = RETAILER
                            webClient {}
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ONE_HUNDRED_PERCENT
                            rolloutStrategy(RolloutPattern.STANDARD)
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(SCROLL_AWAY_FILTER_BAR_MOBILE_261201) {
            staging {
                segments {
                    testSegment("treatment") { directValue { true } }
                    testSegment("control") { directValue { false } }
                    default { directValue { true } }
                }
            }
            production {
                segments {
                    testSegment("treatment") { directValue { true } }
                    testSegment("control") { directValue { false } }
                    audience("mobile app retailers") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                androidClient {
                                    app = App.RETAILER
                                },
                                iOSClient {
                                    app = App.RETAILER
                                    minimum = Version(major = 26, minor = 49, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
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
