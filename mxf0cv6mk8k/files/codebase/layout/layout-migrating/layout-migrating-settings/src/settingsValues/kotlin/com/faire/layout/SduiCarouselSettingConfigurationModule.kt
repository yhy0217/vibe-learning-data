package com.faire.layout

import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.proto.data.Version
import com.faire.proto.settings.AudienceCriteria.UserType.RETAILER
import com.faire.proto.settings.SettingConfiguration.TerminationReason.EXPERIMENT_CONCLUDED_TREATMENT
import com.faire.settings.configuration.SettingConfigurationModule

internal object SduiCarouselSettingConfigurationModule : SettingConfigurationModule(SduiCarouselSetting) {
    override fun configureValues() {
        setting(SDUI_SLATE_CAROUSEL_261006) {
            staging {
                segments {
                    testSegment("test") { directValue { true } }
                    default { directValue { false } }
                }
            }
            production {
                segments {
                    testSegment("test") { directValue { true } }
                    audience("retailer") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                webClient {},
                                iOSClient { minimum = Version(major = 26, minor = 44, patch = 0) },
                                androidClient { minimum = Version(major = 26, minor = 44, patch = 0) },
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
    }
}
