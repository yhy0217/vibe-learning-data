package com.faire.carts

import com.faire.carts.CartSetting.ANDROID_BRAND_CART_REPOSITORY_CACHE_260213
import com.faire.carts.CartSetting.CART_ITEM_ISSUE_AUTO_RESOLUTION_CUTOFF_MONTHS
import com.faire.carts.CartSetting.CART_ITEM_ISSUE_RECALCULATION_CART_AGE_THRESHOLD
import com.faire.carts.CartSetting.CART_UPDATE_COALESCING_LOCK_GIVE_UP_TIME
import com.faire.carts.CartSetting.CART_UPDATE_LOCK_DURATION_MS
import com.faire.carts.CartSetting.COMPUTE_BRAND_CART_DETAILS_JOB_BATCH_SIZE
import com.faire.carts.CartSetting.DAILY_REFRESH_BRAND_CART_DETAILS_CART_AGE_THRESHOLD_DAYS
import com.faire.carts.CartSetting.DAILY_REFRESH_BRAND_CART_DETAILS_CONFIG
import com.faire.carts.CartSetting.DAILY_REFRESH_BRAND_CART_DETAILS_TASK_ENABLED_260205
import com.faire.carts.CartSetting.DISCOVERY_NET_90_TERMS_SIDE_CART_UPSELL_XP_260108
import com.faire.carts.CartSetting.ENABLE_ATC_CONFETTI_XP_260814
import com.faire.carts.CartSetting.ENABLE_BRAND_CART_DETAILS_DARK_READ_COMPARISON_260211
import com.faire.carts.CartSetting.ENABLE_BRAND_CART_DETAILS_RECOMPUTE_JOB_PUBLISHING_260203
import com.faire.carts.CartSetting.ENABLE_BRAND_CART_FBF_STATUS_SYNC_260603
import com.faire.carts.CartSetting.ENABLE_CARTS_SHIP_TO_ADDRESS_RESOLVER_260828
import com.faire.carts.CartSetting.ENABLE_CART_CTA_PATHS_260202
import com.faire.carts.CartSetting.ENABLE_CART_DATA_FETCHER_PRODUCER_GRAPH_260102
import com.faire.carts.CartSetting.ENABLE_CART_FILTER_IMPROVEMENTS_260202
import com.faire.carts.CartSetting.ENABLE_CART_ITEM_CHECKOUT_EVENT_LOGGING_261117
import com.faire.carts.CartSetting.ENABLE_CART_ITEM_ISSUE_PRICE_SHADOW_LOOKUP
import com.faire.carts.CartSetting.ENABLE_CART_ITEM_PRICE_DROP_BRAZE_EVENT_261209
import com.faire.carts.CartSetting.ENABLE_CART_MULTI_SELECT_IMPROVEMENTS_260108
import com.faire.carts.CartSetting.ENABLE_CART_PROMO_IMPROVEMENTS_260506
import com.faire.carts.CartSetting.ENABLE_CART_UPDATE_COALESCING_LOCK_260603
import com.faire.carts.CartSetting.ENABLE_CART_UPDATE_PRODUCER_GRAPH_XP_261124
import com.faire.carts.CartSetting.ENABLE_CART_UPDATE_RESPONSE_SHADOW_COMPARISON_261124
import com.faire.carts.CartSetting.ENABLE_COMPOSED_OPTION_STYLE_CACHE_WARMING_260821
import com.faire.carts.CartSetting.ENABLE_FIX_CART_ISSUES_ENDPOINT_260514
import com.faire.carts.CartSetting.ENABLE_FIX_CART_ISSUES_ENDPOINT_260601
import com.faire.carts.CartSetting.ENABLE_MULTI_BRAND_CART_NEW_RETAILERS_260603
import com.faire.carts.CartSetting.ENABLE_PREPACK_PACK_LEVEL_STOCK_ISSUE_261014
import com.faire.carts.CartSetting.ENABLE_REC_MODELS_CARTS_260422
import com.faire.carts.CartSetting.ENABLE_REC_MODELS_CARTS_260622
import com.faire.carts.CartSetting.ENABLE_RETAILER_CART_ENGAGEMENT_SIGNALS_261002
import com.faire.carts.CartSetting.ENABLE_RETAILER_COACH_CART_BANNER_261211
import com.faire.carts.CartSetting.ENABLE_SAVE_FOR_LATER_CART_REDESIGN_251203
import com.faire.carts.CartSetting.ENABLE_VARIATION_BASED_OPTION_STYLES_260820
import com.faire.carts.CartSetting.FAIRE_SOURCE_BRAND_CART_SELECTION_XP_260914
import com.faire.carts.CartSetting.FAIRE_SOURCE_CART_COLLABORATORS_260818
import com.faire.carts.CartSetting.FAIRE_SOURCE_CART_CTA_XP_260429
import com.faire.carts.CartSetting.FS_CART_MULTI_USER_SUPPORT_261028
import com.faire.carts.CartSetting.FS_CART_MULTI_USER_SUPPORT_261201
import com.faire.carts.CartSetting.GLOBAL_SIDE_CART_260925
import com.faire.carts.CartSetting.HIGH_RETURNER_CART_VOLUME_OVERFLOW_CENTS
import com.faire.carts.CartSetting.INCLUDE_PENDING_MARKET_PROMOS_IN_DARK_READS_261020
import com.faire.carts.CartSetting.IOS_LAZY_CART_SUMMARY_250801
import com.faire.carts.CartSetting.LIVE_OOS_CART_ITEMS_PREPACK_261117
import com.faire.carts.CartSetting.LIVE_OOS_VALIDATION_NON_PREPACK_260324
import com.faire.carts.CartSetting.LOG_CART_ITEM_ISSUE_CREATION_DELETION
import com.faire.carts.CartSetting.LOG_PREPACK_PRICE_LOOKUP
import com.faire.carts.CartSetting.MAX_BRAND_CART_DETAILS_RECOMPUTE_JOBS_PER_BATCH
import com.faire.carts.CartSetting.MAX_CART_ITEM_ISSUE_EVENT_RETRIES
import com.faire.carts.CartSetting.MAX_ENTITIES_FOR_BRAND_CART_DETAILS_RECOMPUTE_JOB
import com.faire.carts.CartSetting.MOBILE_BRAND_CART_HIDE_TAB_BAR_261207
import com.faire.carts.CartSetting.MOBILE_CART_BADGE_OPTIMISTIC_UPDATES_261001
import com.faire.carts.CartSetting.MOBILE_CART_COMPACT_ITEMS_260824
import com.faire.carts.CartSetting.MOBILE_CART_FOOTER_REDESIGN_260821
import com.faire.carts.CartSetting.MOBILE_CART_ORGANIZATION_260508
import com.faire.carts.CartSetting.MOBILE_CART_TITLE_TOP_APP_BAR_260714
import com.faire.carts.CartSetting.MOBILE_CHECKOUT_CTA_ON_TOAST_260724
import com.faire.carts.CartSetting.MOBILE_FS_CART_BRAND_LEVEL_INTERACTIONS_260722
import com.faire.carts.CartSetting.MOBILE_IMPROVE_TOTALS_VISIBILITY_260609
import com.faire.carts.CartSetting.MOBILE_MULTI_BRAND_CART_TOAST_261006
import com.faire.carts.CartSetting.MOBILE_PREDICTIVE_CART_FEEDBACK_260820
import com.faire.carts.CartSetting.MULTI_BRAND_ACTIONS_MAX_MOVE_DELETE_BRAND_COUNT
import com.faire.carts.CartSetting.PRODUCT_BACK_IN_STOCK_NOTIFICATION_ELIGIBILITY_DAYS_CUTOFF
import com.faire.carts.CartSetting.PRODUCT_BACK_IN_STOCK_NOTIFICATION_ITEM_ADDED_TO_CART_DAYS_CUTOFF
import com.faire.carts.CartSetting.PRODUCT_BACK_IN_STOCK_NOTIFICATION_MAX_CANDIDATE_BRAND_CARTS
import com.faire.carts.CartSetting.PRODUCT_BACK_IN_STOCK_NOTIFICATION_MAX_CANDIDATE_ITEMS
import com.faire.carts.CartSetting.PRODUCT_BACK_IN_STOCK_NOTIFICATION_MIN_STOCK_OUT_MINUTES
import com.faire.carts.CartSetting.PRODUCT_BACK_IN_STOCK_NOTIFICATION_RESTOCK_AGE_PENALTY_USD_CENTS_PER_DAY
import com.faire.carts.CartSetting.PRODUCT_VARIATION_MAP_EVENT_CONSUMER_BATCH_SIZE
import com.faire.carts.CartSetting.PUBLISH_CART_ITEM_ISSUE_REFRESH_AFTER_CART_UPDATE_261203
import com.faire.carts.CartSetting.RECOMPUTE_BRAND_CART_DETAILS_JOB_DEBOUNCE_SECONDS
import com.faire.carts.CartSetting.SERVE_CART_SUMMARY_FROM_CARTS_260902
import com.faire.carts.CartSetting.SERVE_CHECKOUT_SUMMARY_FROM_CARTS_261116
import com.faire.carts.CartSetting.SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123
import com.faire.carts.CartSetting.SKIP_AUTO_RESOLUTION_ON_CART_FETCHES_XP_261211
import com.faire.carts.CartSetting.STOCK_LABEL_IN_CART_XP_260420
import com.faire.carts.CartSetting.SYSTEM_RECOMPUTE_BRAND_CART_DETAILS_JOB_DEBOUNCE_SECONDS
import com.faire.carts.CartSetting.UNLISTED_PRODUCTS_REQUESTS_MAX_REQUESTED_PRICE_CENTS
import com.faire.carts.CartSetting.USE_GET_SUMMARY_ENDPOINT_190226
import com.faire.proto.client.ClientVersion
import com.faire.proto.data.Version
import com.faire.proto.settings.AudienceCriteria
import com.faire.proto.settings.AudienceCriteria.UserType.RETAILER
import com.faire.proto.settings.SettingConfiguration.TerminationReason.EXPERIMENT_CONCLUDED_CONTROL
import com.faire.proto.settings.SettingConfiguration.TerminationReason.EXPERIMENT_CONCLUDED_TREATMENT
import com.faire.proto.settings.SettingConfiguration.TerminationReason.EXPERIMENT_ERROR_INCORRECT_ASSIGNMENT
import com.faire.proto.settings.SettingConfiguration.TerminationReason.EXPERIMENT_ERROR_LOW_FEATURE_QUALITY
import com.faire.proto.settings.SettingConfiguration.TerminationReason.EXPERIMENT_SUSPENDED
import com.faire.proto.settings.SettingConfiguration.TerminationReason.EXPERIMENT_TERMINATED_CHANGE_OF_MIND
import com.faire.proto.settings.ThreeVariantXP
import com.faire.settings.configuration.SettingConfigurationModule
import com.faire.settings.dsl.RolloutPattern
import com.faire.settings.dsl.partialBooleanRollout
import com.faire.settings.types.DurationValue

internal object CartSettingConfigurationModule : SettingConfigurationModule(CartSetting) {
    override fun configureValues() {
        setting(IOS_LAZY_CART_SUMMARY_250801) {
            staging { singleValue { true } }
            production {
                segments {
                    iOS(app = ClientVersion.App.RETAILER, minimum = Version(major = 25, minor = 34, patch = 0)) {
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                        }
                    }
                    default {
                        directValue { false }
                    }
                }
            }
        }

        setting(HIGH_RETURNER_CART_VOLUME_OVERFLOW_CENTS) {
            staging { singleValue { 100_00L } }
            production { singleValue { 100_00L } }
        }

        setting(MAX_CART_ITEM_ISSUE_EVENT_RETRIES) {
            staging { singleValue { 3 } }
            production { singleValue { 3 } }
        }

        setting(ENABLE_CART_ITEM_ISSUE_PRICE_SHADOW_LOOKUP) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }

        setting(MULTI_BRAND_ACTIONS_MAX_MOVE_DELETE_BRAND_COUNT) {
            staging { singleValue { 500 } }
            production { singleValue { 500 } }
        }

        setting(LOG_CART_ITEM_ISSUE_CREATION_DELETION) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(LOG_PREPACK_PRICE_LOOKUP) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(UNLISTED_PRODUCTS_REQUESTS_MAX_REQUESTED_PRICE_CENTS) {
            staging { singleValue { 1000_00L } }
            production { singleValue { 1000_00L } }
        }

        setting(CART_ITEM_ISSUE_RECALCULATION_CART_AGE_THRESHOLD) {
            productionAndStaging { singleValue { DurationValue.ofDays(180) } }
        }

        setting(CART_ITEM_ISSUE_AUTO_RESOLUTION_CUTOFF_MONTHS) {
            staging { singleValue { 6 } }
            production { singleValue { 6 } }
        }

        setting(PRODUCT_VARIATION_MAP_EVENT_CONSUMER_BATCH_SIZE) {
            productionAndStaging { singleValue { 25 } }
        }

        setting(ENABLE_SAVE_FOR_LATER_CART_REDESIGN_251203) {
            staging {
                segments {
                    testSegment("override") { directValue { true } }
                    default { directValue { true } }
                }
            }
            production {
                segments {
                    testSegment("override") { directValue { true } }
                    audience("logged-in-retailers") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            clients = mutableListOf(
                                webClient {},
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 25, minor = 51, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 25, minor = 51, patch = 0)
                                },
                            )
                        }
                        partialRollout(controlValue = false, treatmentValue = true) {
                            traffic = ONE_HUNDRED_PERCENT
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(ENABLE_PREPACK_PACK_LEVEL_STOCK_ISSUE_261014) {
            staging { singleValue { true } }
            production {
                partialBooleanRollout {
                    traffic = ONE_HUNDRED_PERCENT
                    rolloutStrategy(RolloutPattern.STANDARD)
                }
            }
        }
        setting(LIVE_OOS_CART_ITEMS_PREPACK_261117) {
            staging { singleValue { true } }
            production {
                partialBooleanRollout {
                    traffic = ONE_HUNDRED_PERCENT
                    rolloutStrategy(RolloutPattern.GRANULAR)
                }
            }
        }
        setting(LIVE_OOS_VALIDATION_NON_PREPACK_260324) {
            staging {
                segments {
                    testSegment("override") { directValue { true } }
                    default { directValue { true } }
                }
            }
            production {
                segments {
                    testSegment("override") { directValue { true } }
                    audience("logged-in retailers") {
                        criteria {
                            userType = RETAILER
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                            ending = EXPERIMENT_ERROR_INCORRECT_ASSIGNMENT
                        }
                        active = false
                    }
                    default { directValue { false } }
                }
            }
        }
        setting(ENABLE_CART_MULTI_SELECT_IMPROVEMENTS_260108) {
            staging { singleValue { true } }
            production {
                segments {
                    audience(name = "ios-retailer-relaunch") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            clients = mutableListOf(
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 11, patch = 0)
                                },
                            )
                        }

                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ONE_HUNDRED_PERCENT
                            treatmentRatio = ONE_HUNDRED_PERCENT
                            ending = EXPERIMENT_CONCLUDED_TREATMENT
                        }
                    }
                    audience("retailer-users") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            webClient {}
                            androidClient {
                                app = ClientVersion.App.RETAILER
                                minimum = Version(major = 26, minor = 4, patch = 0)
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

        setting(ENABLE_RETAILER_CART_ENGAGEMENT_SIGNALS_261002) {
            staging { singleValue { true } }
            production {
                partialBooleanRollout {
                    traffic = ONE_HUNDRED_PERCENT
                    rolloutStrategy(RolloutPattern.STANDARD)
                }
            }
        }

        setting(ENABLE_CART_ITEM_PRICE_DROP_BRAZE_EVENT_261209) {
            staging { singleValue { true } }
            production { singleValue { false } }
        }

        setting(ENABLE_CART_DATA_FETCHER_PRODUCER_GRAPH_260102) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }

        setting(DISCOVERY_NET_90_TERMS_SIDE_CART_UPSELL_XP_260108) {
            staging {
                segments {
                    testSegment("treatment") { directValue { true } }
                    testSegment("control") { directValue { false } }
                    default { directValue { true } }
                }
            }
            production {
                abTest(controlValue = false, treatmentValue = true) {
                    traffic = ONE_HUNDRED_PERCENT
                }
            }
        }

        setting(PRODUCT_BACK_IN_STOCK_NOTIFICATION_ELIGIBILITY_DAYS_CUTOFF) {
            staging { singleValue { 30 } }
            production { singleValue { 30 } }
        }

        setting(PRODUCT_BACK_IN_STOCK_NOTIFICATION_ITEM_ADDED_TO_CART_DAYS_CUTOFF) {
            staging { singleValue { 180 } }
            production { singleValue { 180 } }
        }

        setting(PRODUCT_BACK_IN_STOCK_NOTIFICATION_MIN_STOCK_OUT_MINUTES) {
            staging { singleValue { 5 } }
            production { singleValue { 60 } }
        }

        setting(PRODUCT_BACK_IN_STOCK_NOTIFICATION_MAX_CANDIDATE_ITEMS) {
            productionAndStaging { singleValue { 50 } }
        }

        setting(PRODUCT_BACK_IN_STOCK_NOTIFICATION_MAX_CANDIDATE_BRAND_CARTS) {
            productionAndStaging { singleValue { 20 } }
        }

        setting(PRODUCT_BACK_IN_STOCK_NOTIFICATION_RESTOCK_AGE_PENALTY_USD_CENTS_PER_DAY) {
            productionAndStaging { singleValue { 20_00L } }
        }

        setting(ENABLE_CART_FILTER_IMPROVEMENTS_260202) {
            staging {
                segments {
                    testSegment("override-enabled") { directValue { true } }
                    testSegment("override-disabled") { directValue { false } }
                    default { directValue { false } }
                }
            }
            production {
                segments {
                    testSegment("override") { directValue { true } }
                    audience("logged-in-retailers") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            clients = mutableListOf(
                                webClient {},
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 12, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 12, patch = 0)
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

        setting(ENABLE_CART_PROMO_IMPROVEMENTS_260506) {
            staging {
                segments {
                    testSegment("test") { directValue { false } }
                    default { directValue { true } }
                }
            }
            production {
                segments {
                    testSegment("test") { directValue { true } }
                    audience("logged-in-retailers") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            clients = mutableListOf(
                                webClient {},
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 20, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 20, patch = 0)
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

        setting(SERVE_CART_SUMMARY_FROM_CARTS_260902) {
            staging { singleValue { true } }
            production {
                segments {
                    testSegment("override") { directValue { true } }
                    audience(name = "iOS ≥ 26.39.0 and Android ≥ 26.39.0") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            clients = mutableListOf(
                                webClient {},
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 39, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 39, patch = 0)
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

        setting(SERVE_CHECKOUT_SUMMARY_FROM_CARTS_261116) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }

        setting(RECOMPUTE_BRAND_CART_DETAILS_JOB_DEBOUNCE_SECONDS) {
            productionAndStaging { singleValue { 5L } }
        }

        setting(SYSTEM_RECOMPUTE_BRAND_CART_DETAILS_JOB_DEBOUNCE_SECONDS) {
            productionAndStaging { singleValue { 60L } }
        }

        setting(MAX_ENTITIES_FOR_BRAND_CART_DETAILS_RECOMPUTE_JOB) {
            productionAndStaging { singleValue { 100 } }
        }

        setting(MAX_BRAND_CART_DETAILS_RECOMPUTE_JOBS_PER_BATCH) {
            productionAndStaging { singleValue { 10 } }
        }

        setting(ENABLE_BRAND_CART_DETAILS_DARK_READ_COMPARISON_260211) {
            staging { partialBooleanRollout { traffic = ONE_HUNDRED_PERCENT } }
            production { partialBooleanRollout { traffic = ZERO_PERCENT } }
        }

        setting(INCLUDE_PENDING_MARKET_PROMOS_IN_DARK_READS_261020) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }

        setting(ENABLE_BRAND_CART_DETAILS_RECOMPUTE_JOB_PUBLISHING_260203) {
            staging { partialBooleanRollout { traffic = ONE_HUNDRED_PERCENT } }
            production { partialBooleanRollout { traffic = ZERO_PERCENT } }
        }

        setting(COMPUTE_BRAND_CART_DETAILS_JOB_BATCH_SIZE) {
            productionAndStaging { singleValue { 100 } }
        }

        setting(DAILY_REFRESH_BRAND_CART_DETAILS_CART_AGE_THRESHOLD_DAYS) {
            productionAndStaging { singleValue { 180L } }
        }

        setting(DAILY_REFRESH_BRAND_CART_DETAILS_TASK_ENABLED_260205) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }

        setting(DAILY_REFRESH_BRAND_CART_DETAILS_CONFIG) {
            staging {
                singleValue {
                    CartSetting.dailyRefreshBrandCartDetailsConfig(
                        enabled = false,
                        jobBatchSize = 100,
                        cartAgeThresholdMaxDays = 180,
                        cartAgeThresholdMinDays = 1,
                    )
                }
            }
            production {
                singleValue {
                    CartSetting.dailyRefreshBrandCartDetailsConfig(
                        enabled = false,
                        jobBatchSize = 100,
                        cartAgeThresholdMaxDays = 180,
                        cartAgeThresholdMinDays = 1,
                    )
                }
            }
        }

        setting(ENABLE_CART_CTA_PATHS_260202) {
            staging {
                segments {
                    testSegment("treatment") { directValue { true } }
                    testSegment("control") { directValue { false } }
                    default { directValue { false } }
                }
            }
            production {
                segments {
                    audience("retailer-users") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            webClient {}
                            androidClient {
                                app = ClientVersion.App.RETAILER
                                minimum = Version(major = 26, minor = 6, patch = 0)
                            }
                            iOSClient {
                                app = ClientVersion.App.RETAILER
                                minimum = Version(major = 26, minor = 6, patch = 0)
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

        setting(USE_GET_SUMMARY_ENDPOINT_190226) {
            staging { singleValue { true } }
            production {
                segments {
                    audience("Android>=26.8.0") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            androidClient {
                                app = ClientVersion.App.RETAILER
                                minimum = Version(major = 26, minor = 8, patch = 0)
                            }
                        }
                        partialBooleanRollout { traffic = APP_STORE_ROLLOUT_ALLOCATION }
                    }
                    audience("iOS>=26.8.0") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            iOSClient {
                                app = ClientVersion.App.RETAILER
                                minimum = Version(major = 26, minor = 8, patch = 0)
                            }
                        }
                        partialBooleanRollout { traffic = APP_STORE_ROLLOUT_ALLOCATION }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(CartSetting.CART_FILTER_SECTION_DISPLAY_ORDER) {
            productionAndStaging {
                singleValue { CartSetting.DEFAULT_CART_FILTER_SECTION_DISPLAY_ORDER }
            }
        }

        setting(ANDROID_BRAND_CART_REPOSITORY_CACHE_260213) {
            staging { singleValue { true } }
            production {
                segments {
                    audience(name = "Android>=26.15.0") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            androidClient {
                                app = ClientVersion.App.RETAILER
                                minimum = Version(major = 26, minor = 15, patch = 0)
                            }
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = APP_STORE_ROLLOUT_ALLOCATION
                            treatmentRatio = ONE_HUNDRED_PERCENT
                            ending = EXPERIMENT_CONCLUDED_TREATMENT
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(STOCK_LABEL_IN_CART_XP_260420) {
            staging { singleValue { true } }
            production {
                segments {
                    audience(name = "Android ≥ 26.17.0 and iOS ≥ 26.14.0") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            clients = mutableListOf(
                                webClient {},
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 14, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 17, patch = 0)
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

        setting(FAIRE_SOURCE_CART_CTA_XP_260429) {
            staging {
                segments {
                    testSegment("treatment") { directValue { true } }
                    testSegment("control") { directValue { false } }
                    default { directValue { false } }
                }
            }
            production {
                segments {
                    audience(name = "iOS ≥ 26.18.0 and Android ≥ 26.18.0") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            clients = mutableListOf(
                                webClient {},
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 18, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 18, patch = 0)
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

        setting(ENABLE_REC_MODELS_CARTS_260422) {
            staging {
                segments {
                    testSegment("CONTROL") { directValue { ThreeVariantXP.Bucket.CONTROL } }
                    testSegment("T1") { directValue { ThreeVariantXP.Bucket.VARIANT_2 } }
                    testSegment("T2") { directValue { ThreeVariantXP.Bucket.VARIANT_3 } }
                    default { directValue { ThreeVariantXP.Bucket.CONTROL } }
                }
            }
            production {
                experiment {
                    traffic = ZERO_PERCENT
                    ending = EXPERIMENT_TERMINATED_CHANGE_OF_MIND
                    control("CONTROL") {
                        ratio = ONE_HUNDRED_PERCENT
                        value = ThreeVariantXP.Bucket.CONTROL
                    }
                    treatment("T1") {
                        ratio = ZERO_PERCENT
                        value = ThreeVariantXP.Bucket.VARIANT_2
                    }
                    treatment("T2") {
                        ratio = ZERO_PERCENT
                        value = ThreeVariantXP.Bucket.VARIANT_3
                    }
                }
            }
        }

        setting(ENABLE_REC_MODELS_CARTS_260622) {
            staging { singleValue { ThreeVariantXP.Bucket.CONTROL } }
            production {
                abTest(
                    controlValue = ThreeVariantXP.Bucket.CONTROL,
                    treatmentValue = ThreeVariantXP.Bucket.VARIANT_2,
                ) {
                    traffic = ZERO_PERCENT
                    ending = EXPERIMENT_CONCLUDED_CONTROL
                }
            }
        }

        setting(MOBILE_CART_ORGANIZATION_260508) {
            staging { singleValue { true } }
            production {
                segments {
                    audience("native mobile≥26.23.0") {
                        criteria {
                            userType = RETAILER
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
                            traffic = ONE_HUNDRED_PERCENT
                            treatmentRatio = ONE_HUNDRED_PERCENT
                            ending = EXPERIMENT_CONCLUDED_TREATMENT
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(MOBILE_IMPROVE_TOTALS_VISIBILITY_260609) {
            staging { singleValue { true } }
            production {
                segments {
                    audience("native mobile≥26.26.0_v2") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 40, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 26, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ONE_HUNDRED_PERCENT
                            treatmentRatio = ONE_HUNDRED_PERCENT
                            ending = EXPERIMENT_CONCLUDED_TREATMENT
                        }
                    }
                    audience("native mobile≥26.26.0") {
                        active = false
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 26, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            ending = EXPERIMENT_ERROR_LOW_FEATURE_QUALITY
                            traffic = ZERO
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(MOBILE_FS_CART_BRAND_LEVEL_INTERACTIONS_260722) {
            staging { singleValue { true } }
            production {
                segments {
                    audience("native mobile≥26.34.0") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 34, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 34, patch = 0)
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

        setting(MOBILE_CHECKOUT_CTA_ON_TOAST_260724) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }

        setting(MOBILE_MULTI_BRAND_CART_TOAST_261006) {
            staging { singleValue { true } }
            production {
                segments {
                    audience(name = "iOS ≥ 26.50.0 and Android ≥ 26.49.0 - relaunch 261214") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            clients = mutableListOf(
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 50, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 49, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = APP_STORE_ROLLOUT_ALLOCATION
                        }
                    }
                    audience(name = "iOS ≥ 26.49.0 and Android ≥ 26.49.0 - relaunch 261207") {
                        active = false
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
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
                            ending = EXPERIMENT_ERROR_INCORRECT_ASSIGNMENT
                            traffic = ZERO
                        }
                    }
                    audience(name = "iOS ≥ 26.45.0 and Android ≥ 26.45.0 - relaunch 261204") {
                        active = false
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            clients = mutableListOf(
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 45, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 45, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            ending = EXPERIMENT_TERMINATED_CHANGE_OF_MIND
                            traffic = ZERO
                        }
                    }
                    audience(name = "iOS ≥ 26.45.0 and Android ≥ 26.45.0") {
                        active = false
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            clients = mutableListOf(
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 45, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 45, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            ending = EXPERIMENT_ERROR_INCORRECT_ASSIGNMENT
                            traffic = ZERO
                        }
                    }
                    audience(name = "iOS ≥ 26.42.0 and Android ≥ 26.42.0") {
                        active = false
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            clients = mutableListOf(
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 42, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 42, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            ending = EXPERIMENT_ERROR_LOW_FEATURE_QUALITY
                            traffic = ZERO
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(MOBILE_BRAND_CART_HIDE_TAB_BAR_261207) {
            staging {
                segments {
                    testSegment("treatment") { directValue { true } }
                    testSegment("control") { directValue { false } }
                    default { directValue { false } }
                }
            }
            production {
                segments {
                    audience(name = "iOS ≥ 26.50.0 and Android ≥ 26.50.0") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            clients = mutableListOf(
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
                            traffic = APP_STORE_ROLLOUT_ALLOCATION
                            treatmentRatio = FIFTY_PERCENT
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(MOBILE_CART_BADGE_OPTIMISTIC_UPDATES_261001) {
            staging {
                segments {
                    testSegment("treatment") { directValue { true } }
                    testSegment("control") { directValue { false } }
                    default { directValue { false } }
                }
            }
            production {
                segments {
                    audience(name = "iOS≥26.41.0") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            iOSClient {
                                app = ClientVersion.App.RETAILER
                                minimum = Version(major = 26, minor = 41, patch = 0)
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

        setting(MOBILE_PREDICTIVE_CART_FEEDBACK_260820) {
            staging { singleValue { true } }
            production {
                segments {
                    audience(name = "iOS≥26.36.0") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            iOSClient {
                                app = ClientVersion.App.RETAILER
                                minimum = Version(major = 26, minor = 36, patch = 0)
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

        setting(MOBILE_CART_TITLE_TOP_APP_BAR_260714) {
            staging { singleValue { true } }
            production {
                segments {
                    audience("native mobile≥26.29.0") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 29, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 29, patch = 0)
                                },
                            )
                        }
                        partialBooleanRollout { traffic = APP_STORE_ROLLOUT_ALLOCATION }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(MOBILE_CART_FOOTER_REDESIGN_260821) {
            staging { singleValue { true } }
            production {
                segments {
                    audience("native mobile≥26.35.0") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 35, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 35, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = APP_STORE_ROLLOUT_ALLOCATION
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(MOBILE_CART_COMPACT_ITEMS_260824) {
            staging { singleValue { false } }
            production {
                segments {
                    audience("compact_cart_mobile_26_36") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 36, patch = 0)
                                },
                                androidClient {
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
                    audience("xp_rollout≥26.34.0") {
                        active = false
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 34, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 34, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                            ending = EXPERIMENT_SUSPENDED
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        @Suppress("DEPRECATION")
        setting(ENABLE_FIX_CART_ISSUES_ENDPOINT_260514) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }

        setting(ENABLE_FIX_CART_ISSUES_ENDPOINT_260601) {
            staging { singleValue { false } }
            production {
                segments {
                    audience("logged-in-retailers") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                            ending = EXPERIMENT_TERMINATED_CHANGE_OF_MIND
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(ENABLE_BRAND_CART_FBF_STATUS_SYNC_260603) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(ENABLE_VARIATION_BASED_OPTION_STYLES_260820) {
            staging { singleValue { true } }
            production { partialBooleanRollout { traffic = ONE_HUNDRED_PERCENT } }
        }

        setting(ENABLE_COMPOSED_OPTION_STYLE_CACHE_WARMING_260821) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(ENABLE_CART_UPDATE_COALESCING_LOCK_260603) {
            staging { singleValue { true } }
            production {
                partialBooleanRollout {
                    traffic = ONE_HUNDRED_PERCENT
                    rolloutStrategy(RolloutPattern.STANDARD)
                }
            }
        }

        setting(CART_UPDATE_COALESCING_LOCK_GIVE_UP_TIME) {
            productionAndStaging { singleValue { 500L } }
        }

        setting(CART_UPDATE_LOCK_DURATION_MS) {
            productionAndStaging { singleValue { 3000L } }
        }

        setting(SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123) {
            staging {
                segments {
                    testSegment("treatment") { directValue { true } }
                    testSegment("control") { directValue { false } }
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

        setting(ENABLE_CART_UPDATE_PRODUCER_GRAPH_XP_261124) {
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
                    default {
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ONE_HUNDRED_PERCENT
                            rolloutStrategy(RolloutPattern.GRANULAR)
                        }
                    }
                }
            }
        }

        setting(ENABLE_CART_UPDATE_RESPONSE_SHADOW_COMPARISON_261124) {
            staging { partialBooleanRollout { traffic = ONE_HUNDRED_PERCENT } }
            production { partialBooleanRollout { traffic = ONE_PERCENT } }
        }

        setting(PUBLISH_CART_ITEM_ISSUE_REFRESH_AFTER_CART_UPDATE_261203) {
            staging { partialBooleanRollout { traffic = ONE_HUNDRED_PERCENT } }
            production { partialBooleanRollout { traffic = ONE_PERCENT } }
        }

        setting(SKIP_AUTO_RESOLUTION_ON_CART_FETCHES_XP_261211) {
            staging {
                segments {
                    testSegment("treatment") { directValue { true } }
                    testSegment("control") { directValue { false } }
                    default { directValue { true } }
                }
            }
            production {
                abTest(controlValue = false, treatmentValue = true) {
                    traffic = ONE_HUNDRED_PERCENT
                    rolloutStrategy(RolloutPattern.STANDARD)
                }
            }
        }

        setting(ENABLE_MULTI_BRAND_CART_NEW_RETAILERS_260603) {
            staging { singleValue { true } }
            production {
                segments {
                    testSegment("override-treatment") { directValue { true } }
                    default {
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ONE_HUNDRED_PERCENT
                            treatmentRatio = ONE_HUNDRED_PERCENT
                            ending = EXPERIMENT_CONCLUDED_TREATMENT
                        }
                    }
                }
            }
        }

        setting(ENABLE_ATC_CONFETTI_XP_260814) {
            staging { singleValue { true } }
            production {
                segments {
                    testSegment("treatment") { directValue { true } }
                    testSegment("control") { directValue { false } }
                    audience("web-retailers - relaunch 261208") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                webClient { },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ONE_HUNDRED_PERCENT
                            treatmentRatio = FIFTY_PERCENT
                        }
                    }
                    audience("android-retailers ≥ 26.49.0 - relaunch 261208") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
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
                    audience("ios-retailers ≥ 26.49.0 - relaunch 261208") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                iOSClient {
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
                    audience("web-retailers") {
                        active = false
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                webClient { },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            ending = EXPERIMENT_TERMINATED_CHANGE_OF_MIND
                            traffic = ZERO
                            treatmentRatio = FIFTY_PERCENT
                        }
                    }
                    audience("android-retailers") {
                        active = false
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 38, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            ending = EXPERIMENT_TERMINATED_CHANGE_OF_MIND
                            traffic = ZERO
                            treatmentRatio = FIFTY_PERCENT
                        }
                    }
                    audience("ios-retailers") {
                        active = false
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 38, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            ending = EXPERIMENT_TERMINATED_CHANGE_OF_MIND
                            traffic = ZERO
                            treatmentRatio = FIFTY_PERCENT
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(FAIRE_SOURCE_CART_COLLABORATORS_260818) {
            staging { singleValue { true } }
            production {
                segments {
                    audience("logged-in-retailers") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            clients = mutableListOf(
                                webClient {},
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 35, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 35, patch = 0)
                                },
                            )
                        }
                        directValue { true }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(ENABLE_CARTS_SHIP_TO_ADDRESS_RESOLVER_260828) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }

        setting(FAIRE_SOURCE_BRAND_CART_SELECTION_XP_260914) {
            staging {
                segments {
                    testSegment("override-treatment") { directValue { true } }
                    default { directValue { false } }
                }
            }
            production {
                segments {
                    testSegment("override-treatment") { directValue { true } }
                    default { directValue { false } }
                }
            }
        }

        setting(FS_CART_MULTI_USER_SUPPORT_261028) {
            staging { singleValue { true } }
            production { singleValue { false } }
        }

        setting(FS_CART_MULTI_USER_SUPPORT_261201) {
            staging { singleValue { true } }
            production {
                segments {
                    audience(name = "iOS≥26.48.0 Android≥26.48.0") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            clients = mutableListOf(
                                webClient {},
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 48, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 48, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = APP_STORE_ROLLOUT_ALLOCATION
                            treatmentRatio = ONE_HUNDRED_PERCENT
                            ending = EXPERIMENT_CONCLUDED_TREATMENT
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(GLOBAL_SIDE_CART_260925) {
            staging {
                segments {
                    testSegment("treatment") { directValue { true } }
                    testSegment("control") { directValue { false } }
                    default { directValue { false } }
                }
            }
            production {
                segments {
                    audience("web-retailers") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                webClient {},
                            )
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

        setting(ENABLE_CART_ITEM_CHECKOUT_EVENT_LOGGING_261117) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(ENABLE_RETAILER_COACH_CART_BANNER_261211) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }
    }
}
