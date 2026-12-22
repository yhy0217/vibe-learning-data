package com.faire.layout

import com.faire.layout.CartRecommendationSetting.CART_LIST_RECOMMENDATIONS_API_ENABLED_260831
import com.faire.layout.CartRecommendationSetting.CART_PAGE_REORDER_CAROUSEL_API_ENABLED_260624
import com.faire.layout.CartRecommendationSetting.CART_PAGE_REORDER_CAROUSEL_ENABLED_260407
import com.faire.layout.CartRecommendationSetting.CART_PAGE_REORDER_CAROUSEL_MAX_PRODUCTS
import com.faire.layout.CartRecommendationSetting.CART_PAGE_REORDER_CAROUSEL_MIN_PRODUCTS
import com.faire.layout.CartRecommendationSetting.CART_PAGE_REORDER_CAROUSEL_REORDER_LOOKBACK_DAYS
import com.faire.layout.CartRecommendationSetting.CART_RECOMMENDATIONS_RPC_CANDIDATE_COUNT
import com.faire.layout.CartRecommendationSetting.COMPLETE_YOUR_CART_ATC_TOAST_V2_261204
import com.faire.layout.CartRecommendationSetting.FULL_CART_RECOMMENDATIONS_MAX_PRODUCTS
import com.faire.layout.CartRecommendationSetting.FULL_CART_RECOMMENDATIONS_MIN_PRODUCTS
import com.faire.layout.CartRecommendationSetting.GAP_AWARE_CART_RECOMMENDATIONS_ENABLED_260915
import com.faire.layout.CartRecommendationSetting.MIGRATE_CART_LIST_RECOMMENDATIONS_TO_LAYOUT_SERVICE_260921
import com.faire.layout.CartRecommendationSetting.POST_ATC_TOAST_SHOW_MSRP_261007
import com.faire.layout.CartRecommendationSetting.READ_CART_ANCHORS_FROM_CARTS_ENABLED_261030
import com.faire.layout.CartRecommendationSetting.SIDE_CART_RECOMMENDATIONS_MAX_PRODUCTS
import com.faire.layout.CartRecommendationSetting.SIDE_CART_RECOMMENDATIONS_MIN_PRODUCTS
import com.faire.proto.client.ClientVersion
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.Version
import com.faire.proto.settings.AudienceCriteria.UserType.RETAILER
import com.faire.proto.settings.SettingConfiguration.TerminationReason.EXPERIMENT_CONCLUDED_CONTROL
import com.faire.proto.settings.SettingConfiguration.TerminationReason.EXPERIMENT_CONCLUDED_TREATMENT
import com.faire.settings.configuration.SettingConfigurationModule

internal object CartRecommendationSettingConfigurationModule :
    SettingConfigurationModule(CartRecommendationSetting) {
    override fun configureValues() {
        setting(CART_PAGE_REORDER_CAROUSEL_API_ENABLED_260624) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(CART_PAGE_REORDER_CAROUSEL_ENABLED_260407) {
            staging { singleValue { true } }
            production {
                segments {
                    audience("logged-in-retailers") {
                        criteria {
                            userType = RETAILER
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

        setting(CART_PAGE_REORDER_CAROUSEL_MAX_PRODUCTS) {
            productionAndStaging { singleValue { 20 } }
        }

        setting(CART_PAGE_REORDER_CAROUSEL_MIN_PRODUCTS) {
            productionAndStaging { singleValue { 6 } }
        }

        setting(CART_PAGE_REORDER_CAROUSEL_REORDER_LOOKBACK_DAYS) {
            productionAndStaging { singleValue { 14 } }
        }

        setting(SIDE_CART_RECOMMENDATIONS_MIN_PRODUCTS) {
            productionAndStaging { singleValue { 1 } }
        }

        setting(SIDE_CART_RECOMMENDATIONS_MAX_PRODUCTS) {
            productionAndStaging { singleValue { 6 } }
        }

        setting(CART_RECOMMENDATIONS_RPC_CANDIDATE_COUNT) {
            productionAndStaging { singleValue { 50 } }
        }

        setting(FULL_CART_RECOMMENDATIONS_MIN_PRODUCTS) {
            productionAndStaging { singleValue { 4 } }
        }

        setting(FULL_CART_RECOMMENDATIONS_MAX_PRODUCTS) {
            productionAndStaging { singleValue { 20 } }
        }

        setting(MIGRATE_CART_LIST_RECOMMENDATIONS_TO_LAYOUT_SERVICE_260921) {
            staging {
                segments {
                    testSegment("control") { directValue { false } }
                    testSegment("treatment") { directValue { true } }
                    default { directValue { true } }
                }
            }
            production {
                segments {
                    audience("logged-in-retailers web") {
                        active = false
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                webClient {},
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 40, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 40, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                            ending = EXPERIMENT_CONCLUDED_CONTROL
                        }
                    }
                    audience("logged-in-retailers relaunch") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                webClient {},
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 40, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 40, patch = 0)
                                },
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

        setting(CART_LIST_RECOMMENDATIONS_API_ENABLED_260831) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(GAP_AWARE_CART_RECOMMENDATIONS_ENABLED_260915) {
            staging {
                segments {
                    testSegment("override-enabled") { directValue { true } }
                    testSegment("override-disabled") { directValue { false } }
                    default { directValue { false } }
                }
            }
            production {
                segments {
                    testSegment("override-enabled") { directValue { true } }
                    testSegment("override-disabled") { directValue { false } }
                    default { directValue { false } }
                }
            }
        }

        setting(READ_CART_ANCHORS_FROM_CARTS_ENABLED_261030) {
            staging {
                segments {
                    testSegment("override-enabled") { directValue { true } }
                    testSegment("override-disabled") { directValue { false } }
                    default { directValue { false } }
                }
            }
            production {
                segments {
                    testSegment("override-enabled") { directValue { true } }
                    testSegment("override-disabled") { directValue { false } }
                    audience("logged-in-retailers") {
                        criteria {
                            userType = RETAILER
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                            treatmentRatio = FIFTY_PERCENT
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(COMPLETE_YOUR_CART_ATC_TOAST_V2_261204) {
            staging {
                segments {
                    testSegment("override-enabled") { directValue { true } }
                    testSegment("override-disabled") { directValue { false } }
                    default { directValue { false } }
                }
            }
            production {
                segments {
                    testSegment("override-enabled") { directValue { true } }
                    testSegment("override-disabled") { directValue { false } }
                    audience("NAM logged-in retailers web") {
                        criteria {
                            userType = RETAILER
                            countryGroup = CountryGroup.NORTH_AMERICA
                            clients = mutableListOf(webClient {})
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                            treatmentRatio = FIFTY_PERCENT
                        }
                    }
                    audience("non-NAM logged-in retailers web") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(webClient {})
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                            treatmentRatio = FIFTY_PERCENT
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(POST_ATC_TOAST_SHOW_MSRP_261007) {
            staging {
                segments {
                    testSegment("override-enabled") { directValue { true } }
                    testSegment("override-disabled") { directValue { false } }
                    default { directValue { false } }
                }
            }
            production {
                segments {
                    testSegment("override-enabled") { directValue { true } }
                    testSegment("override-disabled") { directValue { false } }
                    default { directValue { false } }
                }
            }
        }
    }
}
