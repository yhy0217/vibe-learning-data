package com.faire.layout

import com.faire.layout.LayoutBrandPageSettings.R2B_STAGING_BYML_STUB_ENABLED
import com.faire.proto.client.ClientVersion
import com.faire.proto.data.LayoutElement.Type.BUY_FROM_SAMPLES_CAROUSEL
import com.faire.proto.data.LayoutElement.Type.HIGHLIGHTED_PRODUCTS_CAROUSEL
import com.faire.proto.data.Version
import com.faire.proto.settings.AudienceCriteria.UserType.RETAILER
import com.faire.proto.settings.SettingConfiguration.TerminationReason.EXPERIMENT_CONCLUDED_CONTROL
import com.faire.settings.configuration.SettingConfigurationModule
import com.faire.settings.dsl.RolloutPattern

internal object LayoutBrandPageSettingsConfigurationModule : SettingConfigurationModule(LayoutBrandPageSettings) {
    override fun configureValues() {
        setting(R2B_STAGING_BYML_STUB_ENABLED) {
            staging {
                segments {
                    testSegment("enabled") { directValue { true } }
                    default { directValue { true } }
                }
            }
            production { singleValue { false } }
        }

        setting(LayoutBrandPageSettings.BRAND_PAGE_BUY_FROM_SAMPLES_LAYOUT_ELEMENT_TYPE) {
            productionAndStaging {
                segments {
                    testSegment("test") {
                        directValue { HIGHLIGHTED_PRODUCTS_CAROUSEL }
                    }
                    audience(name = "logged-in retailers") {
                        criteria {
                            clients = mutableListOf(
                                webClient { },
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 25, minor = 24, patch = 0)
                                },
                            )
                        }
                        directValue { HIGHLIGHTED_PRODUCTS_CAROUSEL }
                    }
                    default { directValue { BUY_FROM_SAMPLES_CAROUSEL } }
                }
            }
        }

        setting(LayoutBrandPageSettings.BRAND_PAGE_GRID_INFINITE_SCROLL_260827) {
            staging {
                segments {
                    testSegment("control") { directValue { false } }
                    testSegment("treatment") { directValue { true } }
                    default { directValue { true } }
                }
            }
            production {
                segments {
                    audience("client viewport logged") {
                        active = false
                        criteria {
                            clients = mutableListOf(
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 43, patch = 0)
                                },
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 45, patch = 0)
                                },
                                webClient { },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                            ending = EXPERIMENT_CONCLUDED_CONTROL
                        }
                    }
                    audience("client viewport logged relaunch") {
                        active = false
                        criteria {
                            clients = mutableListOf(
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 43, patch = 0)
                                },
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 45, patch = 1)
                                },
                                webClient { },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                            ending = EXPERIMENT_CONCLUDED_CONTROL
                        }
                    }
                    audience("relaunch 261202") {
                        criteria {
                            clients = mutableListOf(
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 48, patch = 0)
                                },
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 48, patch = 0)
                                },
                                webClient { },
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

        setting(LayoutBrandPageSettings.IMMERSIVE_BRAND_TILE_BYML_XP_261124) {
            staging {
                segments {
                    testSegment("control") { directValue { false } }
                    testSegment("treatment") { directValue { true } }
                    default { directValue { true } }
                }
            }
            production {
                segments {
                    testSegment("control") { directValue { false } }
                    testSegment("treatment") { directValue { true } }
                    audience("retailers") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                webClient {},
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 50, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 50, patch = 0)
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
