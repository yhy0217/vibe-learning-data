package com.faire.pdp

import com.faire.address.Country
import com.faire.pdp.PdpSetting.DISABLE_PDP_VERTICAL_IMAGE_261014
import com.faire.pdp.PdpSetting.ENABLE_PDP_OPTION_FILTERING_FOR_PREPACKS_260310
import com.faire.pdp.PdpSetting.FABRIC_TAXONOMY_ATTRIBUTE_SLUGS
import com.faire.pdp.PdpSetting.HIDE_PDP_MATERIAL_METAFIELDS_WITH_MATERIALS_SECTION_261120
import com.faire.pdp.PdpSetting.LQ_PDP_DIMENSIONS_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.LQ_PDP_FABRIC_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.LQ_PDP_MATERIAL_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.LQ_PDP_WEIGHT_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.MATERIAL_TAXONOMY_ATTRIBUTE_SLUGS
import com.faire.pdp.PdpSetting.MOBILE_PDP_VERTICAL_IMAGE_RATIO_260929
import com.faire.pdp.PdpSetting.PDP_DESCRIPTION_PREVIEW_LINE_COUNT
import com.faire.pdp.PdpSetting.PDP_EXCLUSIVITY_SHIPPING_ROW_261022
import com.faire.pdp.PdpSetting.PDP_STAGED_PRODUCT_VIDEO_XP_261113
import com.faire.pdp.PdpSetting.PDP_STAGED_PRODUCT_VIDEO_XP_261113_IMPORT_BATCH_ID
import com.faire.pdp.PdpSetting.PDP_VARIANT_ON_PDP_UPSELLS_261020
import com.faire.pdp.PdpSetting.PRODUCT_PAGE_RESPONSE_PRODUCER_GRAPH_THREAD_POOL_SIZE
import com.faire.pdp.PdpSetting.QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727
import com.faire.pdp.PdpSetting.QUICK_ADD_PREVIOUS_QUANTITIES_SUGGESTED_ORDERS_CAP
import com.faire.pdp.PdpSetting.QUICK_ADD_PREVIOUS_QUANTITIES_VARIANTS_260715
import com.faire.pdp.PdpSetting.REMOVE_PDP_PRODUCT_FROM_LQ_IMAGE_WIRE_FILTERING_260106
import com.faire.pdp.PdpSetting.VARIANT_UPSELLS_ON_PDP_DATA_LOADING_261020
import com.faire.pdp.PdpSetting.VERIFIED_PRICE_BADGE_XP_260601
import com.faire.proto.client.ClientVersion
import com.faire.proto.data.Version
import com.faire.proto.settings.AudienceCriteria.UserType.RETAILER
import com.faire.proto.settings.SettingConfiguration.TerminationReason.EXPERIMENT_CONCLUDED_CONTROL
import com.faire.proto.settings.SettingConfiguration.TerminationReason.EXPERIMENT_CONCLUDED_TREATMENT
import com.faire.proto.settings.SettingConfiguration.TerminationReason.EXPERIMENT_ERROR_LOW_FEATURE_QUALITY
import com.faire.settings.configuration.SettingConfigurationModule
import com.faire.settings.dsl.RolloutPattern

internal object PdpSettingConfigurationModule : SettingConfigurationModule(PdpSetting) {
    override fun configureValues() {
        setting(PRODUCT_PAGE_RESPONSE_PRODUCER_GRAPH_THREAD_POOL_SIZE) {
            productionAndStaging { singleValue { 32 } }
        }

        setting(REMOVE_PDP_PRODUCT_FROM_LQ_IMAGE_WIRE_FILTERING_260106) {
            staging {
                segments {
                    testSegment("override") { directValue { false } }
                    default { directValue { true } }
                }
            }
            production {
                segments {
                    testSegment("override") { directValue { false } }
                    default { directValue { true } }
                }
            }
        }

        setting(ENABLE_PDP_OPTION_FILTERING_FOR_PREPACKS_260310) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(HIDE_PDP_MATERIAL_METAFIELDS_WITH_MATERIALS_SECTION_261120) {
            staging { singleValue { true } }
            production { singleValue { false } }
        }

        setting(MATERIAL_TAXONOMY_ATTRIBUTE_SLUGS) {
            productionAndStaging {
                singleValue {
                    listOf(
                        "ta-material-jewelry", // Jewelry Material (2023.01)
                        "ta-home-decor-hard-material", // Home Decor Hard Material
                        "ta-material-hard-materials-toys", // Hard material (e.g. toys)
                        "ta-material-candle", // Candle material
                        "ta-material-candles-xp-q2-2025", // Material - Candles XP Q2 2025
                        "ta-bedding-linen-material", // Bedding & Linen Material
                        "ta-material-pet-utilities", // Pet utilities material
                        "ta-material-cloth", // Cloth material
                        "ta-material-cleaning", // Cleaning material
                        "ta-material-skin-care", // Skin care material
                        "ta-planter-material", // Planter Material
                        "ta-lighting-base-material", // Lighting Base Material
                        "ta-pet-bed-fill-material", // Pet Bed Fill Material
                        "ta-wick-material-candles-xp-q2-2025", // Wick Material - Candles XP Q2 2025
                    )
                }
            }
        }

        setting(FABRIC_TAXONOMY_ATTRIBUTE_SLUGS) {
            productionAndStaging {
                singleValue {
                    listOf(
                        "ta-fabric-text-attribute-for-apparel", // Brand-provided fabric text (e.g. "100% silk")
                        "ta-fabric-apparel", // Fabric (apparel categories)
                        "ta-home-decor-fabric", // Home Decor Fabric
                    )
                }
            }
        }

        setting(LQ_PDP_FABRIC_ATTRIBUTE_SLUG) {
            productionAndStaging { singleValue { "ta-lq-fabric" } }
        }

        setting(LQ_PDP_MATERIAL_ATTRIBUTE_SLUG) {
            productionAndStaging { singleValue { "ta-lq-material" } }
        }

        setting(LQ_PDP_DIMENSIONS_ATTRIBUTE_SLUG) {
            productionAndStaging { singleValue { "ta-lq-dimensions" } }
        }

        setting(LQ_PDP_WEIGHT_ATTRIBUTE_SLUG) {
            productionAndStaging { singleValue { "ta-lq-weight" } }
        }

        setting(VERIFIED_PRICE_BADGE_XP_260601) {
            staging {
                segments {
                    testSegment("disabled_override") { directValue { false } }
                    default { directValue { true } }
                }
            }
            production {
                segments {
                    testSegment("enabled_override") { directValue { true } }
                    audience("US Retailers") {
                        criteria {
                            country = Country.USA
                            userType = RETAILER
                            webClient {}
                            iOSClient { minimum = Version(major = 26, minor = 24, patch = 0) }
                            androidClient { minimum = Version(major = 26, minor = 24, patch = 0) }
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

        setting(PDP_DESCRIPTION_PREVIEW_LINE_COUNT) {
            productionAndStaging {
                segments {
                    audience("web") {
                        criteria { webClient {} }
                        directValue { 3 }
                    }
                    audience("ios") {
                        criteria {
                            iOSClient {
                                app = ClientVersion.App.RETAILER
                            }
                        }
                        directValue { 3 }
                    }
                    audience("android") {
                        criteria {
                            androidClient {
                                app = ClientVersion.App.RETAILER
                            }
                        }
                        directValue { 3 }
                    }
                    default { directValue { 3 } }
                }
            }
        }

        setting(QUICK_ADD_PREVIOUS_QUANTITIES_VARIANTS_260715) {
            staging {
                segments {
                    testSegment("enabled") { directValue { true } }
                    testSegment("disabled") { directValue { false } }
                    default { directValue { true } }
                }
            }
            production {
                segments {
                    audience("logged-in retailers") {
                        criteria {
                            userType = RETAILER
                            webClient {}
                            iOSClient { minimum = Version(major = 26, minor = 35, patch = 0) }
                            androidClient { minimum = Version(major = 26, minor = 36, patch = 0) }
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

        setting(QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727) {
            staging {
                segments {
                    testSegment("enabled") { directValue { true } }
                    testSegment("disabled") { directValue { false } }
                    default { directValue { true } }
                }
            }
            production {
                partialRollout(controlValue = false, treatmentValue = true) {
                    traffic = ONE_HUNDRED_PERCENT
                    rolloutStrategy(RolloutPattern.GRANULAR)
                }
            }
        }

        setting(QUICK_ADD_PREVIOUS_QUANTITIES_SUGGESTED_ORDERS_CAP) {
            productionAndStaging { singleValue { 5 } }
        }

        setting(DISABLE_PDP_VERTICAL_IMAGE_261014) {
            staging {
                segments {
                    testSegment("enabled_override") { directValue { true } }
                    default { directValue { false } }
                }
            }
            production {
                segments {
                    testSegment("enabled_override") { directValue { true } }
                    iOS(
                        app = ClientVersion.App.RETAILER,
                        maximum = Version(major = 26, minor = 40, patch = 99),
                        name = "ios-retailer ≤26.40",
                    ) {
                        directValue { true }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(MOBILE_PDP_VERTICAL_IMAGE_RATIO_260929) {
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
                    audience("iOS ≥ v26.47.0 - Android ≥ v26.45.0 - Web") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                webClient {},
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 47, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 45, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = APP_STORE_ROLLOUT_ALLOCATION
                            treatmentRatio = FIFTY_PERCENT
                        }
                    }
                    audience("iOS ≥ v26.45.0 - Android ≥ v26.45.0") {
                        active = false
                        criteria {
                            userType = RETAILER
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
                            traffic = ZERO_PERCENT
                            ending = EXPERIMENT_ERROR_LOW_FEATURE_QUALITY
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(PDP_VARIANT_ON_PDP_UPSELLS_261020) {
            staging {
                segments {
                    testSegment("enabled") { directValue { true } }
                    testSegment("disabled") { directValue { false } }
                    default { directValue { true } }
                }
            }
            production {
                segments {
                    audience("logged-in retailers") {
                        criteria {
                            userType = RETAILER
                            webClient {}
                            iOSClient { minimum = Version(major = 26, minor = 43, patch = 0) }
                            androidClient { minimum = Version(major = 26, minor = 43, patch = 0) }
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

        setting(VARIANT_UPSELLS_ON_PDP_DATA_LOADING_261020) {
            staging {
                segments {
                    testSegment("enabled") { directValue { true } }
                    testSegment("disabled") { directValue { false } }
                    default { directValue { true } }
                }
            }
            production { singleValue { false } }
        }

        setting(PDP_EXCLUSIVITY_SHIPPING_ROW_261022) {
            staging { singleValue { true } }
            production { singleValue { false } }
        }

        setting(PDP_STAGED_PRODUCT_VIDEO_XP_261113_IMPORT_BATCH_ID) {
            productionAndStaging { singleValue { "shopify-oneshot-261207" } }
        }

        setting(PDP_STAGED_PRODUCT_VIDEO_XP_261113) {
            staging {
                segments {
                    testSegment("control") { directValue { false } }
                    testSegment("treatment") { directValue { true } }
                    testSegment("testing") { directValue { true } }
                    default { directValue { false } }
                }
            }
            production {
                segments {
                    testSegment("testing") { directValue { true } }
                    audience("Eligible clients") {
                        criteria {
                            webClient {}
                            androidClient {}
                            iOSClient { minimum = Version(major = 26, minor = 47, patch = 0) }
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
    }
}
