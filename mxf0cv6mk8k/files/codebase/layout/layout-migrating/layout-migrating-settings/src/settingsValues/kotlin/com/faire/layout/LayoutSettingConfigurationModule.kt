@file:Suppress("MaxLineLength")

package com.faire.layout

import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C1_DEFAULT
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C2_DEFAULT
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C3_DEFAULT
import com.faire.layout.DynamicCategoryPageLayoutRecommendersRankingValues.APPAREL_RETAILER_CATEGORY_PAGE_LAYOUT_CONFIGURATION
import com.faire.layout.DynamicCategoryPageLayoutRecommendersRankingValues.CORE_RETAILER_CATEGORY_PAGE_LAYOUT_CONFIGURATION
import com.faire.layout.LayoutSetting.BRAND_PAGE_GFS_PROMO_CARD_DNH_261027
import com.faire.layout.LayoutSetting.BRAND_PAGE_LAYOUT_COMPOSER_THREAD_POOL_SIZE
import com.faire.layout.LayoutSetting.BRAND_REFINEMENT_PROMO_BANNERS_XP_261215
import com.faire.layout.LayoutSetting.DISABLE_SDUI_FPS_COMPONENTS_FOR_NAVIGATION_PATH_SUFFIX
import com.faire.layout.LayoutSetting.ENABLE_CART_PAGE_PYML_PRODUCT_TOKENS_CACHE_261124
import com.faire.layout.LayoutSetting.ENABLE_LOGGED_OUT_C3_HERO_BANNER_261005
import com.faire.layout.LayoutSetting.ENABLE_LOGGED_OUT_C4_HERO_PRODUCT_GRID_261023
import com.faire.layout.LayoutSetting.ENABLE_PRODUCTS_YOU_MAY_LIKE_MULTIMODAL_KNN_CACHE_260527
import com.faire.layout.LayoutSetting.ENABLE_REAL_C4_FOR_LOGGED_OUT_FAN_TILES_261026
import com.faire.layout.LayoutSetting.LAYOUT_COMPILER_PRODUCER_GRAPH_THREAD_POOL_SIZE
import com.faire.layout.LayoutSetting.LAYOUT_INFERENCE_SERVICE_SHADOW_MODELS
import com.faire.layout.LayoutSetting.PRODUCT_PAGE_MORE_FROM_BRAND_THREAD_POOL_SIZE
import com.faire.layout.LayoutSetting.PSLY_ASSIGNMENT_PLACEHOLDER_261030
import com.faire.layout.LayoutSetting.SHADOW_READ_LAYOUT_SERVICE_CART_LIST_260903
import com.faire.layout.LayoutSetting.SHADOW_READ_LAYOUT_SERVICE_LOGGED_OUT_CATEGORY_PAGE_260814
import com.faire.layout.LayoutSetting.SHADOW_READ_LAYOUT_SERVICE_PRODUCT_DETAIL_PAGE_260920
import com.faire.layout.LayoutSetting.SHADOW_READ_LAYOUT_SERVICE_PRODUCT_PAGE_260623
import com.faire.layout.LayoutSetting.SHADOW_READ_LAYOUT_SERVICE_PRODUCT_PROMO_MESSAGES_260921
import com.faire.layout.LayoutSetting.USE_EMPTY_CART_LAYOUT_COMPILER_260529
import com.faire.proto.client.ClientVersion.App
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.Version
import com.faire.proto.settings.AudienceCriteria
import com.faire.proto.settings.AudienceCriteria.UserType.RETAILER
import com.faire.proto.settings.SettingConfiguration.TerminationReason.EXPERIMENT_CONCLUDED_CONTROL
import com.faire.proto.settings.SettingConfiguration.TerminationReason.EXPERIMENT_CONCLUDED_TREATMENT
import com.faire.settings.configuration.SettingConfigurationModule
import com.faire.settings.dsl.RolloutPattern
import com.faire.settings.dsl.partialBooleanRollout

internal object LayoutSettingConfigurationModule : SettingConfigurationModule(LayoutSetting) {
    override fun configureValues() {
        setting(LayoutSetting.LAYOUT_ELEMENT_DATA_LIMIT_220420) {
            staging { singleValue { 30 } }
            production { singleValue { 30 } }
        }

        setting(LayoutSetting.LAYOUT_ELEMENT_DATA_MIN_LIMIT) {
            productionAndStaging { singleValue { 5 } }
        }

        setting(LayoutSetting.CATEGORY_PAGE_LAYOUT_CONFIGURATION) {
            productionAndStaging {
                segments {
                    audience("Apparel retailers") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            isApparelRetailer = true
                            clients = mutableListOf(
                                webClient {},
                            )
                        }
                        directValue { APPAREL_RETAILER_CATEGORY_PAGE_LAYOUT_CONFIGURATION }
                    }
                    audience("Core retailers") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            isApparelRetailer = false
                            clients = mutableListOf(
                                webClient {},
                            )
                        }
                        directValue { CORE_RETAILER_CATEGORY_PAGE_LAYOUT_CONFIGURATION }
                    }
                    default {
                        directValue {
                            // C4-C6 taxonomy paths have no entry here and intentionally fall through
                            // CategoryPageLayoutCompiler.computeRankingKey to FALLBACK_TEMPLATE.
                            mapOf(
                                C1_DEFAULT to listOf(),
                                C2_DEFAULT to listOf(),
                                C3_DEFAULT to listOf(),
                            )
                        }
                    }
                }
            }
        }

        setting(LayoutSetting.SDUI_BROWSE_DATA_LOGGING_PARALLELIZE) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(LayoutSetting.PDP_REC_SUBTITLES_261105) {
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
                    audience("retailers-web-android-and-ios-min-26.46.0") {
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
                                    minimum = Version(major = 26, minor = 46, patch = 0)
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

        setting(LayoutSetting.SIMILAR_PRODUCTS_MAX_PRODUCTS_FROM_SAME_BRAND) {
            staging { singleValue { 1 } }
            production { singleValue { 1 } }
        }

        setting(ENABLE_PRODUCTS_YOU_MAY_LIKE_MULTIMODAL_KNN_CACHE_260527) {
            productionAndStaging { singleValue { false } }
        }

        setting(LayoutSetting.PYML_REDUCED_SIMILAR_PRODUCTS_FETCH_XP_261125) {
            staging {
                segments {
                    testSegment("control") { directValue { false } }
                    testSegment("treatment") { directValue { true } }
                    default { directValue { false } }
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

        setting(ENABLE_CART_PAGE_PYML_PRODUCT_TOKENS_CACHE_261124) {
            staging { singleValue { true } }
            production {
                segments {
                    testSegment("enabled") { directValue { true } }
                    testSegment("disabled") { directValue { false } }
                    default {
                        partialBooleanRollout {
                            traffic = ONE_HUNDRED_PERCENT
                            rolloutStrategy(RolloutPattern.STANDARD)
                        }
                    }
                }
            }
        }

        setting(PSLY_ASSIGNMENT_PLACEHOLDER_261030) {
            staging { singleValue { true } }
            prerelease { singleValue { true } }
            production {
                segments {
                    testSegment("test") { directValue = true }
                    default { directValue = true }
                }
            }
        }

        setting(USE_EMPTY_CART_LAYOUT_COMPILER_260529) {
            staging {
                segments {
                    testSegment("test") { directValue = true }
                    default { directValue = false }
                }
            }
            production {
                segments {
                    testSegment("test") { directValue = true }
                    default { directValue = false }
                }
            }
        }

        setting(LayoutSetting.SDUI_APP_FPS_PAGE_SIZE) {
            staging {
                segments {
                    audience(name = "Android") {
                        criteria {
                            clients = mutableListOf(
                                androidClient {
                                    app = App.RETAILER
                                    minimum = Version(major = 24, minor = 21, patch = 0)
                                },
                            )
                        }
                        directValue { 6L }
                    }
                    audience(name = "iOS") {
                        criteria {
                            clients = mutableListOf(
                                iOSClient {
                                    app = App.RETAILER
                                    minimum = Version(major = 24, minor = 25, patch = 0)
                                },
                            )
                        }
                        directValue { 10L }
                    }
                    default { directValue { 10L } }
                }
            }
            production {
                segments {
                    audience(name = "Android") {
                        criteria {
                            clients = mutableListOf(
                                androidClient {
                                    app = App.RETAILER
                                    minimum = Version(major = 24, minor = 21, patch = 0)
                                },
                            )
                        }
                        directValue { 6L }
                    }
                    audience(name = "iOS") {
                        criteria {
                            clients = mutableListOf(
                                iOSClient {
                                    app = App.RETAILER
                                    minimum = Version(major = 24, minor = 25, patch = 0)
                                },
                            )
                        }
                        directValue { 10L }
                    }
                    default { directValue { 10L } }
                }
            }
        }

        setting(DISABLE_SDUI_FPS_COMPONENTS_FOR_NAVIGATION_PATH_SUFFIX) {
            staging { singleValue { setOf() } }
            production { singleValue { setOf() } }
        }

        setting(LAYOUT_COMPILER_PRODUCER_GRAPH_THREAD_POOL_SIZE) {
            productionAndStaging { singleValue { 64 } }
        }

        setting(PRODUCT_PAGE_MORE_FROM_BRAND_THREAD_POOL_SIZE) {
            productionAndStaging { singleValue { 16 } }
        }

        setting(BRAND_PAGE_LAYOUT_COMPOSER_THREAD_POOL_SIZE) {
            productionAndStaging { singleValue { 16 } }
        }

        setting(LAYOUT_INFERENCE_SERVICE_SHADOW_MODELS) {
            production {
                segments {
                    audience("Logged-In NAM") {
                        criteria {
                            countryGroup = CountryGroup.NORTH_AMERICA
                            userType = RETAILER
                        }
                        directValue {
                            mapOf<String, List<InferenceServiceShadowModelConfig>>(
                                "LayoutRetailerBrandInsightsFetcher" to listOf(
                                    InferenceServiceShadowModelConfig("ConsolidatedBrandRankerDeepLearningV1", 0.0, 20),
                                ),
                                "more_from_brand.collection_carousel" to listOf(
                                    InferenceServiceShadowModelConfig("ConsolidatedRankerDLV2", 0.0, 10),
                                ),
                                "more_from_brand" to listOf(
                                    InferenceServiceShadowModelConfig("ConsolidatedRankerDLV2", 0.0, 10),
                                ),
                                "similar-brands-carousel" to listOf(
                                    InferenceServiceShadowModelConfig("ConsolidatedBrandRankerDeepLearningV0", 0.0, 20),
                                    InferenceServiceShadowModelConfig("ConsolidatedBrandRankerDeepLearningV1", 0.0, 20),
                                ),
                                "brands-with-similar-styles-carousel" to listOf(
                                    InferenceServiceShadowModelConfig("ConsolidatedBrandRankerDeepLearningV1", 0.0, 20),
                                ),
                            )
                        }
                    }
                    default { directValue { mapOf<String, List<InferenceServiceShadowModelConfig>>() } }
                }
            }
            staging { singleValue { mapOf<String, List<InferenceServiceShadowModelConfig>>() } }
            prerelease { singleValue { mapOf<String, List<InferenceServiceShadowModelConfig>>() } }
        }

        setting(SHADOW_READ_LAYOUT_SERVICE_PRODUCT_PAGE_260623) {
            staging { singleValue { true } }
            prerelease { singleValue { true } }
            production {
                partialBooleanRollout {
                    traffic = ONE_PERCENT
                }
            }
        }

        setting(SHADOW_READ_LAYOUT_SERVICE_PRODUCT_DETAIL_PAGE_260920) {
            productionAndStaging { singleValue { false } }
            prerelease { singleValue { false } }
        }

        setting(SHADOW_READ_LAYOUT_SERVICE_PRODUCT_PROMO_MESSAGES_260921) {
            productionAndStaging { singleValue { false } }
            prerelease { singleValue { false } }
        }

        setting(SHADOW_READ_LAYOUT_SERVICE_LOGGED_OUT_CATEGORY_PAGE_260814) {
            staging { singleValue { true } }
            production {
                partialBooleanRollout {
                    traffic = ONE_PERCENT
                }
            }
        }

        setting(ENABLE_LOGGED_OUT_C3_HERO_BANNER_261005) {
            staging { singleValue { true } }
            production {
                abTest(controlValue = false, treatmentValue = true) {
                    traffic = ONE_HUNDRED_PERCENT
                    treatmentRatio = ONE_HUNDRED_PERCENT
                    ending = EXPERIMENT_CONCLUDED_TREATMENT
                }
            }
        }

        setting(ENABLE_LOGGED_OUT_C4_HERO_PRODUCT_GRID_261023) {
            staging { singleValue { false } }
            prerelease { singleValue { false } }
            production {
                abTest(controlValue = false, treatmentValue = true) {
                    traffic = ONE_HUNDRED_PERCENT
                    treatmentRatio = FIFTY_PERCENT
                }
            }
        }

        setting(ENABLE_REAL_C4_FOR_LOGGED_OUT_FAN_TILES_261026) {
            staging { singleValue { true } }
            prerelease { singleValue { true } }
            production { singleValue { true } }
        }

        setting(SHADOW_READ_LAYOUT_SERVICE_CART_LIST_260903) {
            staging { singleValue { true } }
            production {
                partialBooleanRollout {
                    traffic = TEN_PERCENT
                }
            }
        }

        setting(LayoutSetting.MIGRATE_LOGGED_OUT_PDP_RELATED_PRODUCTS_261022) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(LayoutSetting.MFB_SEARCH_MIGRATION_260707) {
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
                    audience("retailer relaunch 2") {
                        criteria {
                            userType = RETAILER
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ONE_HUNDRED_PERCENT
                            treatmentRatio = ZERO_PERCENT
                            ending = EXPERIMENT_CONCLUDED_CONTROL
                        }
                    }
                    audience("retailer relaunch") {
                        active = false
                        criteria {
                            userType = RETAILER
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ONE_HUNDRED_PERCENT
                            treatmentRatio = ZERO_PERCENT
                            ending = EXPERIMENT_CONCLUDED_CONTROL
                        }
                    }
                    audience("retailer") {
                        active = false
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

        setting(LayoutSetting.ENABLE_MARKET_LIST_BUTTON_260914) {
            staging { singleValue { true } }
            prerelease {
                segments {
                    testSegment("override true") { directValue { true } }
                    audience("Web") {
                        criteria {
                            clients = mutableListOf(
                                webClient {},
                            )
                        }
                        directValue { true }
                    }
                    audience("Mobile") {
                        criteria {
                            clients = mutableListOf(
                                androidClient {},
                                iOSClient {},
                            )
                        }
                        directValue { false }
                    }
                    default { directValue { false } }
                }
            }
            production {
                segments {
                    audience("Web") {
                        criteria {
                            clients = mutableListOf(
                                webClient {},
                            )
                        }
                        directValue { true }
                    }
                    audience("Mobile ≥ 26.41.0") {
                        criteria {
                            clients = mutableListOf(
                                androidClient {
                                    app = App.RETAILER
                                    minimum = Version(major = 26, minor = 41, patch = 0)
                                },
                                iOSClient {
                                    app = App.RETAILER
                                    minimum = Version(major = 26, minor = 41, patch = 0)
                                },
                            )
                        }
                        directValue { true }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(BRAND_PAGE_GFS_PROMO_CARD_DNH_261027) {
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

        setting(BRAND_REFINEMENT_PROMO_BANNERS_XP_261215) {
            productionAndStaging {
                segments {
                    audience("Mobile apps") {
                        criteria {
                            clients = mutableListOf(iOSClient {}, androidClient {})
                        }
                        directValue { false }
                    }
                    default { directValue { false } }
                }
            }
        }
    }
}
