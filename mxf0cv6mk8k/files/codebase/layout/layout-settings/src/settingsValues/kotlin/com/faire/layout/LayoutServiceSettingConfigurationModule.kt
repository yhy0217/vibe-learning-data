package com.faire.layout

import com.faire.layout.LayoutServiceSetting.ADS_SLIDESHOW_SLIDE_DURATION_MS
import com.faire.layout.LayoutServiceSetting.ENABLE_BRAND_CATNAV_NODE_IMAGES
import com.faire.layout.LayoutServiceSetting.ENABLE_BRAND_REVIEW_BANNER_RECOMMENDER_WRITES_BY_RETAILER_260507
import com.faire.layout.LayoutServiceSetting.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_LAYOUT_261202
import com.faire.layout.LayoutServiceSetting.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_IN_LAYOUT_261202
import com.faire.layout.LayoutServiceSetting.ENABLE_LAYOUT_GENERATION_JOBS_REQUESTED_EVENT_CONSUMER
import com.faire.layout.LayoutServiceSetting.ENABLE_LOGGED_OUT_DISCOVER_SDUI_261208
import com.faire.layout.LayoutServiceSetting.ENABLE_SEARCH_MISSIONS_DYNAMO_EVENT_CONSUMER_260415
import com.faire.layout.LayoutServiceSetting.ENABLE_SEARCH_MISSIONS_EMAIL_CANDIDATES_261022
import com.faire.layout.LayoutServiceSetting.ENABLE_SEARCH_MISSIONS_EMAIL_SEND_261117
import com.faire.layout.LayoutServiceSetting.ENABLE_SPLIT_IMAGE_BANNER_SDUI_INSIDER_260720
import com.faire.layout.LayoutServiceSetting.ENABLE_SPLIT_IMAGE_BANNER_SDUI_TRENDS_261023
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_ATC_MINI_SHOP_MAX_RECOMMENDATIONS
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_ATC_MINI_SHOP_RETRIEVAL_OVER_FETCH_MULTIPLIER
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_MAX_ANCHOR_PRODUCTS
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_MAX_RECOMMENDATIONS
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_RETRIEVAL_OVER_FETCH_MULTIPLIER
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_GLOBAL_SEARCH_MESSAGING_BANNER_261020
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_SHOP_PAGE_SIZE
import com.faire.layout.LayoutServiceSetting.HIDE_MISMATCHED_DISCOVER_BRAND_CAROUSEL_XP_261207
import com.faire.layout.LayoutServiceSetting.INSIDER_GLOBAL_SEARCH_BANNER_XP_260911
import com.faire.layout.LayoutServiceSetting.LAYOUT_FILTER_SECTIONS_TITLE_EXECUTOR_THREAD_POOL_SIZE
import com.faire.layout.LayoutServiceSetting.LAYOUT_PDP_MINI_SHOP_BRAND_HEADER_USE_COMPONENT_RECOMMENDER_260714
import com.faire.layout.LayoutServiceSetting.LAYOUT_SEARCH_PAGE_FILTERED_COMPONENTS_THREAD_POOL_SIZE
import com.faire.layout.LayoutServiceSetting.LAYOUT_SEARCH_PAGE_PRODUCT_TILES_THREAD_POOL_SIZE
import com.faire.layout.LayoutServiceSetting.LAYOUT_SEARCH_SUGGESTIONS_EMPTY_PAGE_THREAD_POOL_SIZE
import com.faire.layout.LayoutServiceSetting.LAYOUT_TYPEAHEAD_SEARCH_SUGGESTIONS_THREAD_POOL_SIZE
import com.faire.layout.LayoutServiceSetting.MIGRATE_BRAND_REVIEW_MOBILE_HOMEPAGE_BANNER_RECOMMENDER_260627
import com.faire.layout.LayoutServiceSetting.MIGRATE_BROWSE_TAB_TO_LAYOUT_SERVICE_260910
import com.faire.layout.LayoutServiceSetting.MIGRATE_CATEGORY_AND_BROWSE_PAGE_TO_LAYOUT_SERVICE_260429
import com.faire.layout.LayoutServiceSetting.MIGRATE_HOMEPAGE_API_LAYOUT_SERVICE_260310
import com.faire.layout.LayoutServiceSetting.MIGRATE_MARKET_HERO_BANNER_HOMEPAGE_RECOMMENDER_260624
import com.faire.layout.LayoutServiceSetting.MISSION_EXECUTION_THREAD_POOL_SIZE
import com.faire.layout.LayoutServiceSetting.PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL_261027
import com.faire.layout.LayoutServiceSetting.PDP_MINI_SHOP_BRAND_BESTSELLERS_GATE_ENABLED
import com.faire.layout.LayoutServiceSetting.PDP_MINI_SHOP_PRIORITIZE_MORE_FROM_BRAND_GRID_260629
import com.faire.layout.LayoutServiceSetting.RENAME_REORDER_HUB_260324
import com.faire.layout.LayoutServiceSetting.RENDERABLE_PRODUCT_TILE_GRAPH_SHADOW_READ_XP_261207
import com.faire.layout.LayoutServiceSetting.SDUI_LAYOUT_SIZED_TILES_XP_261026
import com.faire.layout.LayoutServiceSetting.SEARCH_GRID_END_REFINEMENT_CARDS_260820
import com.faire.layout.LayoutServiceSetting.SERVER_DRIVEN_UI_TEST_MODE_ENABLED_240314
import com.faire.layout.LayoutServiceSetting.SIMILAR_PRODUCTS_GRID_PRODUCT_COUNT_260217
import com.faire.layout.LayoutServiceSetting.STORES_LIKE_YOURS_XP_261126
import com.faire.proto.client.ClientVersion
import com.faire.proto.client.ClientVersion.App
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.Version
import com.faire.proto.layout.StoresLikeYoursArm
import com.faire.proto.settings.AudienceCriteria.ServiceGroupRegion
import com.faire.proto.settings.AudienceCriteria.UserType.RETAILER
import com.faire.proto.settings.SettingConfiguration.TerminationReason.EXPERIMENT_CONCLUDED_CONTROL
import com.faire.proto.settings.SettingConfiguration.TerminationReason.EXPERIMENT_CONCLUDED_TREATMENT
import com.faire.settings.configuration.SettingConfigurationModule
import com.faire.settings.dsl.RolloutPattern
import com.faire.settings.dsl.partialBooleanRollout
import com.faire.settings.types.DurationValue

internal object LayoutServiceSettingConfigurationModule : SettingConfigurationModule(LayoutServiceSetting) {
    override fun configureValues() {
        setting(LayoutServiceSetting.PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106) {
            staging {
                segments {
                    testSegment("enabled") { directValue { true } }
                    testSegment("disabled") { directValue { false } }
                    default { directValue { true } }
                }
            }
            production {
                segments {
                    testSegment("enabled") { directValue { true } }
                    testSegment("disabled") { directValue { false } }
                    audience("ios-below-26-47") {
                        criteria {
                            clients = mutableListOf(
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    maximum = Version(major = 26, minor = 46, patch = 999)
                                },
                            )
                        }
                        directValue { false }
                    }
                    default {
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ONE_HUNDRED_PERCENT
                            treatmentRatio = FIFTY_PERCENT
                        }
                    }
                }
            }
        }

        setting(LayoutServiceSetting.LAYOUT_PRODUCT_MODEL_OUT_OF_BAND_PARENT_THROTTLE_WINDOW) {
            productionAndStaging { singleValue { DurationValue.ofMillis(2000) } }
        }

        setting(ADS_SLIDESHOW_SLIDE_DURATION_MS) {
            productionAndStaging { singleValue { 1500 } }
        }

        setting(LAYOUT_SEARCH_PAGE_FILTERED_COMPONENTS_THREAD_POOL_SIZE) {
            productionAndStaging { singleValue { 32 } }
        }

        setting(LAYOUT_FILTER_SECTIONS_TITLE_EXECUTOR_THREAD_POOL_SIZE) {
            productionAndStaging { singleValue { 5 } }
        }

        setting(LAYOUT_SEARCH_PAGE_PRODUCT_TILES_THREAD_POOL_SIZE) {
            productionAndStaging { singleValue { 32 } }
        }

        setting(LAYOUT_SEARCH_SUGGESTIONS_EMPTY_PAGE_THREAD_POOL_SIZE) {
            productionAndStaging { singleValue { 32 } }
        }

        setting(LAYOUT_TYPEAHEAD_SEARCH_SUGGESTIONS_THREAD_POOL_SIZE) {
            productionAndStaging { singleValue { 32 } }
        }

        setting(MISSION_EXECUTION_THREAD_POOL_SIZE) {
            productionAndStaging { singleValue { 3 } }
        }

        setting(SEARCH_GRID_END_REFINEMENT_CARDS_260820) {
            staging {
                segments {
                    testSegment("test") { directValue { true } }
                    default { directValue { false } }
                }
            }
            production {
                segments {
                    testSegment("test") { directValue { true } }
                    audience("Logged-in retailers NAM") {
                        criteria {
                            userType = RETAILER
                            countryGroup = CountryGroup.NORTH_AMERICA
                            clients = mutableListOf(
                                webClient { },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 36, patch = 0)
                                },
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 36, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ONE_HUNDRED_PERCENT
                            treatmentRatio = ZERO_PERCENT
                            ending = EXPERIMENT_CONCLUDED_CONTROL
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(FAIRE_SOURCE_SHOP_PAGE_SIZE) {
            productionAndStaging { singleValue { 40L } }
        }

        setting(FAIRE_SOURCE_ATC_MINI_SHOP_MAX_RECOMMENDATIONS) {
            productionAndStaging { singleValue { 12L } }
        }

        setting(FAIRE_SOURCE_ATC_MINI_SHOP_RETRIEVAL_OVER_FETCH_MULTIPLIER) {
            productionAndStaging { singleValue { 3L } }
        }

        setting(FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_MAX_RECOMMENDATIONS) {
            productionAndStaging { singleValue { 8L } }
        }

        setting(FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_RETRIEVAL_OVER_FETCH_MULTIPLIER) {
            productionAndStaging { singleValue { 3L } }
        }

        setting(FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_MAX_ANCHOR_PRODUCTS) {
            productionAndStaging { singleValue { 10L } }
        }

        setting(ENABLE_SEARCH_MISSIONS_DYNAMO_EVENT_CONSUMER_260415) {
            staging { singleValue { false } }
            production { singleValue { true } }
        }

        setting(ENABLE_SEARCH_MISSIONS_EMAIL_CANDIDATES_261022) {
            productionAndStaging { singleValue { true } }
        }

        setting(ENABLE_SEARCH_MISSIONS_EMAIL_SEND_261117) {
            staging { singleValue { true } }
            production {
                segments {
                    testSegment("override") { directValue { true } }
                    default { partialBooleanRollout { traffic = ONE_HUNDRED_PERCENT } }
                }
            }
        }

        setting(ENABLE_BRAND_CATNAV_NODE_IMAGES) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_IN_LAYOUT_261202) {
            staging { singleValue { true } }
            prerelease { singleValue { true } }
            production {
                segments {
                    testSegment("overrideAsTrue") { directValue { true } }
                    default { directValue { true } }
                }
            }
        }

        setting(ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_LAYOUT_261202) {
            staging { singleValue { true } }
            prerelease { singleValue { true } }
            production {
                segments {
                    testSegment("overrideAsTrue") { directValue { true } }
                    default { directValue { true } }
                }
            }
        }

        setting(ENABLE_LAYOUT_GENERATION_JOBS_REQUESTED_EVENT_CONSUMER) {
            staging { singleValue { true } }
            production {
                segments {
                    serviceAudience(
                        audienceName = "eu-central-1",
                        services = allServices(),
                        containerTypes = allContainerTypes(),
                        regions = regions(ServiceGroupRegion.EU_CENTRAL_1),
                    ) {
                        directValue = true
                    }
                    default {
                        directValue = true
                    }
                }
            }
        }

        setting(ENABLE_SPLIT_IMAGE_BANNER_SDUI_TRENDS_261023) {
            staging { singleValue { true } }
            production {
                segments {
                    audience("faire-funds-users") {
                        criteria {
                            isFaireFundsUser = true
                        }
                        directValue { true }
                    }
                    audience("mobile-min-version") {
                        criteria {
                            clients = mutableListOf(
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 22, patch = 0)
                                },
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 22, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) { traffic = ONE_HUNDRED_PERCENT }
                    }
                    audience("web") {
                        criteria {
                            clients = mutableListOf(
                                webClient { },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) { traffic = ONE_HUNDRED_PERCENT }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(ENABLE_SPLIT_IMAGE_BANNER_SDUI_INSIDER_260720) {
            staging { singleValue { true } }
            production {
                segments {
                    audience("mobile-min-version") {
                        criteria {
                            clients = mutableListOf(
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 22, patch = 0)
                                },
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 22, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) { traffic = ONE_HUNDRED_PERCENT }
                    }
                    audience("web") {
                        criteria {
                            clients = mutableListOf(
                                webClient { },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) { traffic = ONE_HUNDRED_PERCENT }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(ENABLE_LOGGED_OUT_DISCOVER_SDUI_261208) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }

        setting(HIDE_MISMATCHED_DISCOVER_BRAND_CAROUSEL_XP_261207) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(INSIDER_GLOBAL_SEARCH_BANNER_XP_260911) {
            staging { singleValue { true } }
            production {
                segments {
                    testSegment("test") { directValue { true } }
                    audience("web mobile≥26.46.0") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                webClient { },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 46, patch = 0)
                                },
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 46, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ONE_HUNDRED_PERCENT
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(FAIRE_SOURCE_GLOBAL_SEARCH_MESSAGING_BANNER_261020) {
            staging { singleValue { true } }
            production {
                segments {
                    testSegment("test") { directValue { true } }
                    audience("web mobile≥26.46.0") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                webClient { },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 46, patch = 0)
                                },
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 46, patch = 0)
                                },
                            )
                        }
                        partialBooleanRollout {
                            traffic = ONE_HUNDRED_PERCENT
                            rolloutStrategy(RolloutPattern.STANDARD)
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(STORES_LIKE_YOURS_XP_261126) {
            staging {
                segments {
                    testSegment("control") { directValue { StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_CONTROL } }
                    testSegment("signal_chips") {
                        directValue { StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS }
                    }
                    testSegment("matched_copy") {
                        directValue { StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_MATCHED_COPY }
                    }
                    default { directValue { StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS } }
                }
            }
            production {
                experiment {
                    traffic = ZERO_PERCENT
                    control("control") {
                        ratio = bps(3400)
                        value = StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_CONTROL
                    }
                    bucket("signal_chips") {
                        ratio = bps(3300)
                        value = StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS
                    }
                    treatment("matched_copy") {
                        ratio = bps(3300)
                        value = StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_MATCHED_COPY
                    }
                }
            }
        }

        setting(SDUI_LAYOUT_SIZED_TILES_XP_261026) {
            staging { singleValue { true } }
            production {
                segments {
                    audience("android-min-version") {
                        criteria {
                            clients = mutableListOf(
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 44, patch = 0)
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

        setting(RENDERABLE_PRODUCT_TILE_GRAPH_SHADOW_READ_XP_261207) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }

        setting(LayoutServiceSetting.ENABLE_ACTIVE_RETAILER_HOMEPAGE_FORCE_GENERATION) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(SIMILAR_PRODUCTS_GRID_PRODUCT_COUNT_260217) {
            staging {
                segments {
                    testSegment("test") { directValue { 100 } }
                    audience("mobile") {
                        criteria {
                            androidClient { }
                            iOSClient { }
                        }
                        directValue { 24 }
                    }
                    default { directValue { 30 } }
                }
            }
            production {
                segments {
                    testSegment("test") { directValue { 100 } }
                    audience("mobile") {
                        criteria {
                            androidClient { }
                            iOSClient { }
                        }
                        directValue { 24 }
                    }
                    default { directValue { 30 } }
                }
            }
        }

        setting(PDP_MINI_SHOP_PRIORITIZE_MORE_FROM_BRAND_GRID_260629) {
            staging {
                segments {
                    default { directValue { true } }
                }
            }
            production {
                segments {
                    testSegment("enabled") { directValue { true } }
                    testSegment("disabled") { directValue { false } }
                    audience("retailer") {
                        criteria {
                            userType = RETAILER
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                            treatmentRatio = ZERO_PERCENT
                            ending = EXPERIMENT_CONCLUDED_CONTROL
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL_261027) {
            staging {
                segments {
                    testSegment("enabled") { directValue { true } }
                    testSegment("disabled") { directValue { false } }
                    default { directValue { true } }
                }
            }
            production {
                segments {
                    testSegment("enabled") { directValue { true } }
                    testSegment("disabled") { directValue { false } }
                    audience("retailers") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                webClient {},
                                iOSClient {
                                    app = App.RETAILER
                                    minimum = Version(major = 26, minor = 46, patch = 0)
                                },
                                androidClient {
                                    app = App.RETAILER
                                    minimum = Version(major = 26, minor = 47, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ONE_HUNDRED_PERCENT
                            treatmentRatio = FIFTY_PERCENT
                            rolloutStrategy(RolloutPattern.STANDARD)
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(PDP_MINI_SHOP_BRAND_BESTSELLERS_GATE_ENABLED) {
            productionAndStaging { singleValue { true } }
        }

        setting(SERVER_DRIVEN_UI_TEST_MODE_ENABLED_240314) {
            productionAndStaging {
                singleValue { false }
            }
        }

        setting(RENAME_REORDER_HUB_260324) {
            staging {
                segments {
                    testSegment("control") { directValue { false } }
                    testSegment("treatment") { directValue { true } }
                    default { directValue { false } }
                }
            }
            production {
                segments {
                    audience("logged-in-retailers") {
                        criteria {
                            userType = RETAILER
                            webClient {}
                            androidClient {
                                app = App.RETAILER
                                minimum = Version(major = 26, minor = 14, patch = 0)
                            }
                            iOSClient {
                                app = App.RETAILER
                                minimum = Version(major = 26, minor = 14, patch = 0)
                            }
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                            ending = EXPERIMENT_CONCLUDED_CONTROL
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(MIGRATE_HOMEPAGE_API_LAYOUT_SERVICE_260310) {
            staging {
                segments {
                    testSegment("test") { directValue { false } }
                    default { directValue { true } }
                }
            }
            production {
                segments {
                    testSegment { directValue { true } }
                    audience("logged-in retailers") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                androidClient {
                                    app = App.RETAILER
                                    minimum = Version(major = 26, minor = 15, patch = 0)
                                },
                                iOSClient {
                                    app = App.RETAILER
                                    minimum = Version(major = 26, minor = 16, patch = 0)
                                },
                                webClient { },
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

        setting(ENABLE_BRAND_REVIEW_BANNER_RECOMMENDER_WRITES_BY_RETAILER_260507) {
            staging {
                segments {
                    testSegment("test") { directValue { true } }
                    default { directValue { true } }
                }
            }
            production {
                segments {
                    testSegment { directValue { true } }
                    default { directValue { true } }
                }
            }
        }

        setting(MIGRATE_CATEGORY_AND_BROWSE_PAGE_TO_LAYOUT_SERVICE_260429) {
            staging { singleValue { true } }
            production {
                segments {
                    testSegment { directValue { true } }
                    audience(name = "eligible retailers") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                androidClient {
                                    app = App.RETAILER
                                    minimum = Version(major = 26, minor = 18, patch = 0)
                                },
                                iOSClient {
                                    app = App.RETAILER
                                    minimum = Version(major = 26, minor = 18, patch = 0)
                                },
                                webClient { },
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

        setting(MIGRATE_BROWSE_TAB_TO_LAYOUT_SERVICE_260910) {
            staging { singleValue { true } }
            production {
                segments {
                    testSegment { directValue { true } }
                    audience(name = "eligible retailers") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                androidClient {
                                    app = App.RETAILER
                                    minimum = Version(major = 26, minor = 37, patch = 0)
                                },
                                iOSClient {
                                    app = App.RETAILER
                                    minimum = Version(major = 26, minor = 37, patch = 0)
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

        setting(MIGRATE_MARKET_HERO_BANNER_HOMEPAGE_RECOMMENDER_260624) {
            staging { singleValue { true } }
            production {
                segments {
                    testSegment("override true") { directValue { true } }
                    audience("faire-employee-user") {
                        criteria {
                            userType = RETAILER
                            isEmployeeUser = true
                        }
                        directValue { true }
                    }
                    audience("Faire Funds retailers") {
                        criteria {
                            userType = RETAILER
                            isFaireFundsUser = true
                        }
                        directValue { true }
                    }
                    default {
                        partialBooleanRollout {
                            traffic = ONE_HUNDRED_PERCENT
                        }
                    }
                }
            }
        }

        setting(LAYOUT_PDP_MINI_SHOP_BRAND_HEADER_USE_COMPONENT_RECOMMENDER_260714) {
            staging { singleValue { true } }
            production {
                segments {
                    testSegment("override true") { directValue { true } }
                    audience("faire-employee-user") {
                        criteria {
                            userType = RETAILER
                            isEmployeeUser = true
                        }
                        directValue { true }
                    }
                    audience("Faire Funds retailers") {
                        criteria {
                            userType = RETAILER
                            isFaireFundsUser = true
                        }
                        directValue { true }
                    }
                    default {
                        partialBooleanRollout {
                            traffic = ONE_HUNDRED_PERCENT
                        }
                    }
                }
            }
        }

        setting(MIGRATE_BRAND_REVIEW_MOBILE_HOMEPAGE_BANNER_RECOMMENDER_260627) {
            staging { singleValue { true } }
            production {
                segments {
                    testSegment("override true") { directValue { true } }
                    audience("faire-employee-user") {
                        criteria {
                            userType = RETAILER
                            isEmployeeUser = true
                        }
                        directValue { true }
                    }
                    audience("Faire Funds retailers") {
                        criteria {
                            userType = RETAILER
                            isFaireFundsUser = true
                        }
                        directValue { true }
                    }
                    default {
                        partialBooleanRollout {
                            traffic = ONE_HUNDRED_PERCENT
                        }
                    }
                }
            }
        }
    }
}
