package com.faire.layout

import com.faire.layout.LayoutProductDetailPageSettings.ENABLE_LAYOUT_VACATION_BANNER_261214
import com.faire.layout.LayoutProductDetailPageSettings.ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630
import com.faire.layout.LayoutProductDetailPageSettings.IOS_PDP_REWRITE_260326
import com.faire.layout.LayoutProductDetailPageSettings.IOS_PDP_VIDEO_XP_260810
import com.faire.layout.LayoutProductDetailPageSettings.MIGRATE_LOGGED_OUT_PRODUCT_PAGE_LAYOUT_POST_261210
import com.faire.layout.LayoutProductDetailPageSettings.MIGRATE_PRODUCT_DETAIL_PAGE_TO_LAYOUT_SERVICE_261016
import com.faire.layout.LayoutProductDetailPageSettings.MOBILE_PDP_BRAND_PROMO_MODAL_XP_261125
import com.faire.layout.LayoutProductDetailPageSettings.MOBILE_PDP_FIND_SIMILAR_CTA_260817
import com.faire.layout.LayoutProductDetailPageSettings.MOBILE_PDP_FIND_SIMILAR_CTA_V2_261026
import com.faire.layout.LayoutProductDetailPageSettings.MOBILE_PDP_HIDE_ATC_FOOTER_ON_SCROLL_261201
import com.faire.layout.LayoutProductDetailPageSettings.MOBILE_PDP_PERSISTENT_MIN_TRACKER_261204
import com.faire.layout.LayoutProductDetailPageSettings.MOBILE_STATEFUL_ADD_TO_CART_260430
import com.faire.layout.LayoutProductDetailPageSettings.PDP_BRAND_PROMO_MODAL_XP_261116
import com.faire.layout.LayoutProductDetailPageSettings.PDP_CONTINUE_YOUR_SEARCH_ENABLED
import com.faire.layout.LayoutProductDetailPageSettings.PDP_CONTINUE_YOUR_SEARCH_TITLE_MAX_QUERY_LENGTH
import com.faire.proto.client.ClientVersion
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.Version
import com.faire.proto.settings.AudienceCriteria.UserType.RETAILER
import com.faire.proto.settings.SettingConfiguration.TerminationReason.EXPERIMENT_CONCLUDED_TREATMENT
import com.faire.proto.settings.SettingConfiguration.TerminationReason.EXPERIMENT_ERROR_EXPERIMENT_DESIGN_FLAW
import com.faire.proto.settings.SettingConfiguration.TerminationReason.EXPERIMENT_ERROR_LOW_FEATURE_QUALITY
import com.faire.proto.settings.SettingConfiguration.TerminationReason.EXPERIMENT_TERMINATED_CHANGE_OF_MIND
import com.faire.settings.configuration.SettingConfigurationModule
import com.faire.settings.dsl.RolloutPattern

internal object LayoutProductDetailPageSettingConfigurationModule :
    SettingConfigurationModule(LayoutProductDetailPageSettings) {
    override fun configureValues() {
        setting(MOBILE_PDP_HIDE_ATC_FOOTER_ON_SCROLL_261201) {
            staging { singleValue { true } }
            production {
                segments {
                    testSegment("control") { directValue { false } }
                    testSegment("treatment") { directValue { true } }
                    audience("Faire Funds retailers") {
                        criteria {
                            userType = RETAILER
                            isFaireFundsUser = true
                            clients = mutableListOf(
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 49, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 49, patch = 0)
                                },
                            )
                        }
                        directValue { true }
                    }
                    audience("Apps ≥ v26.49.0") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 49, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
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

        setting(MOBILE_PDP_PERSISTENT_MIN_TRACKER_261204) {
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
                    audience("iOS ≥ 26.49.0 and Android ≥ 26.49.0") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 49, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 49, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = APP_STORE_ROLLOUT_ALLOCATION
                            treatmentRatio = FIFTY_PERCENT
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(ENABLE_LAYOUT_VACATION_BANNER_261214) {
            staging { singleValue { false } }
            production {
                segments {
                    audience("Web and apps ≥ 26.50.0") {
                        criteria {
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
                        partialRollout(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(MIGRATE_PRODUCT_DETAIL_PAGE_TO_LAYOUT_SERVICE_261016) {
            staging { singleValue { true } }
            production {
                segments {
                    audience("Faire Funds retailers") {
                        criteria {
                            userType = RETAILER
                            isFaireFundsUser = true
                            clients = mutableListOf(
                                webClient {},
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 43, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 42, patch = 0)
                                },
                            )
                        }
                        directValue { true }
                    }
                    audience("eligible-retailers") {
                        criteria {
                            retailer {
                                isFaireFundsUser = false
                            }
                            clients = mutableListOf(
                                webClient {},
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 43, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 42, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ONE_HUNDRED_PERCENT
                            rolloutStrategy(RolloutPattern.GRANULAR)
                        }
                    }
                    default {
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                        }
                    }
                }
            }
        }

        setting(MIGRATE_LOGGED_OUT_PRODUCT_PAGE_LAYOUT_POST_261210) {
            productionAndStaging { singleValue { false } }
        }

        setting(PDP_CONTINUE_YOUR_SEARCH_TITLE_MAX_QUERY_LENGTH) {
            productionAndStaging { singleValue { 30 } }
        }

        setting(PDP_CONTINUE_YOUR_SEARCH_ENABLED) {
            productionAndStaging { singleValue { true } }
        }

        setting(MOBILE_STATEFUL_ADD_TO_CART_260430) {
            staging { singleValue { true } }
            production {
                segments {
                    audience("iOS ≥ v26.44.0 - Android ≥ v26.44.0 - holdout relaunch") {
                        active = false
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 44, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 44, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                            ending = EXPERIMENT_TERMINATED_CHANGE_OF_MIND
                        }
                    }
                    audience("iOS ≥ v26.44.0 - Android ≥ v26.44.0") {
                        active = false
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 44, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 44, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                            ending = EXPERIMENT_TERMINATED_CHANGE_OF_MIND
                        }
                    }
                    audience("iOS ≥ v26.33.0 - Android ≥ v26.33.0") {
                        active = false
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 33, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 33, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                            ending = EXPERIMENT_ERROR_LOW_FEATURE_QUALITY
                        }
                    }
                    audience("iOS ≥ v26.23.0 - Android ≥ v26.23.0") {
                        active = false
                        criteria {
                            clients = mutableListOf(
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 23, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 23, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                            ending = EXPERIMENT_TERMINATED_CHANGE_OF_MIND
                        }
                    }
                    audience("iOS ≥ v26.20.0") {
                        active = false
                        criteria {
                            iOSClient {
                                app = ClientVersion.App.RETAILER
                                minimum = Version(major = 26, minor = 20, patch = 0)
                            }
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                            ending = EXPERIMENT_ERROR_LOW_FEATURE_QUALITY
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(IOS_PDP_REWRITE_260326) {
            staging {
                segments {
                    testSegment("enabled_override") { directValue { true } }
                    testSegment("disabled_override") { directValue { false } }
                    default { directValue { true } }
                }
            }
            production {
                segments {
                    testSegment("enabled_override") { directValue { true } }
                    testSegment("disabled_override") { directValue { false } }
                    audience("faire-employee-user") {
                        criteria {
                            userType = RETAILER
                            isEmployeeUser = true
                            clients = mutableListOf(
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 22, patch = 0)
                                },
                            )
                        }
                        directValue { true }
                    }
                    audience("ios-pdp-rewrite-26-31-relaunch") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 31, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ONE_HUNDRED_PERCENT
                            treatmentRatio = ONE_HUNDRED_PERCENT
                            ending = EXPERIMENT_CONCLUDED_TREATMENT
                        }
                    }
                    audience("ios-pdp-rewrite-26-27-rehash") {
                        active = false
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 27, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                            ending = EXPERIMENT_ERROR_LOW_FEATURE_QUALITY
                        }
                    }
                    audience("iOS Retailer XP 26.27 Relaunch") {
                        active = false
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 27, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                        }
                    }
                    audience("iOS Retailer XP Launch") {
                        active = false
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 26, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(IOS_PDP_VIDEO_XP_260810) {
            staging {
                segments {
                    audience("iOS ≥ v26.33.0") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 33, patch = 0)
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
                    audience("iOS ≥ v26.33.0") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 33, patch = 0)
                                },
                            )
                        }
                        directValue { true }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(MOBILE_PDP_FIND_SIMILAR_CTA_260817) {
            staging {
                segments {
                    testSegment("enabled_override") { directValue { true } }
                    testSegment("disabled_override") { directValue { false } }
                    default { directValue { false } }
                }
            }
            production {
                segments {
                    testSegment("enabled_override") { directValue { true } }
                    testSegment("disabled_override") { directValue { false } }
                    audience("NAM") {
                        criteria {
                            countryGroup = CountryGroup.NORTH_AMERICA
                            userType = RETAILER
                            iOSClient {
                                app = ClientVersion.App.RETAILER
                                minimum = Version(major = 26, minor = 37, patch = 0)
                            }
                            androidClient {
                                app = ClientVersion.App.RETAILER
                                minimum = Version(major = 26, minor = 37, patch = 0)
                            }
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                            ending = EXPERIMENT_ERROR_EXPERIMENT_DESIGN_FLAW
                        }
                        active = false
                    }
                    audience("non-NAM") {
                        criteria {
                            userType = RETAILER
                            iOSClient {
                                app = ClientVersion.App.RETAILER
                                minimum = Version(major = 26, minor = 37, patch = 0)
                            }
                            androidClient {
                                app = ClientVersion.App.RETAILER
                                minimum = Version(major = 26, minor = 37, patch = 0)
                            }
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                            ending = EXPERIMENT_ERROR_EXPERIMENT_DESIGN_FLAW
                        }
                        active = false
                    }
                    audience("ios and android") {
                        criteria {
                            userType = RETAILER
                            iOSClient {
                                app = ClientVersion.App.RETAILER
                                minimum = Version(major = 26, minor = 37, patch = 0)
                            }
                            androidClient {
                                app = ClientVersion.App.RETAILER
                                minimum = Version(major = 26, minor = 37, patch = 0)
                            }
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                            ending = EXPERIMENT_ERROR_EXPERIMENT_DESIGN_FLAW
                        }
                        active = false
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(MOBILE_PDP_FIND_SIMILAR_CTA_V2_261026) {
            staging {
                segments {
                    testSegment("enabled_override") { directValue { true } }
                    testSegment("disabled_override") { directValue { false } }
                    default { directValue { true } }
                }
            }
            production {
                segments {
                    testSegment("enabled_override") { directValue { true } }
                    testSegment("disabled_override") { directValue { false } }
                    audience("NAM") {
                        criteria {
                            countryGroup = CountryGroup.NORTH_AMERICA
                            userType = RETAILER
                            iOSClient {
                                app = ClientVersion.App.RETAILER
                                minimum = Version(major = 26, minor = 43, patch = 0)
                            }
                            androidClient {
                                app = ClientVersion.App.RETAILER
                                minimum = Version(major = 26, minor = 43, patch = 0)
                            }
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ONE_HUNDRED_PERCENT
                            treatmentRatio = ONE_HUNDRED_PERCENT
                            ending = EXPERIMENT_CONCLUDED_TREATMENT
                        }
                    }
                    audience("non-NAM") {
                        criteria {
                            userType = RETAILER
                            iOSClient {
                                app = ClientVersion.App.RETAILER
                                minimum = Version(major = 26, minor = 43, patch = 0)
                            }
                            androidClient {
                                app = ClientVersion.App.RETAILER
                                minimum = Version(major = 26, minor = 43, patch = 0)
                            }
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

        setting(PDP_BRAND_PROMO_MODAL_XP_261116) {
            staging {
                segments {
                    testSegment("control") { directValue { false } }
                    testSegment("treatment") { directValue { true } }
                    default { directValue { true } }
                }
            }
            production {
                abTest(controlValue = false, treatmentValue = true) {
                    traffic = ONE_HUNDRED_PERCENT
                    treatmentRatio = ONE_HUNDRED_PERCENT
                    ending = EXPERIMENT_CONCLUDED_TREATMENT
                }
            }
        }

        setting(MOBILE_PDP_BRAND_PROMO_MODAL_XP_261125) {
            staging {
                segments {
                    testSegment("control") { directValue { false } }
                    testSegment("treatment") { directValue { true } }
                    default { directValue { true } }
                }
            }
            production {
                abTest(controlValue = false, treatmentValue = true) {
                    traffic = ONE_HUNDRED_PERCENT
                    treatmentRatio = FIFTY_PERCENT
                    rolloutStrategy(RolloutPattern.STANDARD)
                }
            }
        }
    }
}
