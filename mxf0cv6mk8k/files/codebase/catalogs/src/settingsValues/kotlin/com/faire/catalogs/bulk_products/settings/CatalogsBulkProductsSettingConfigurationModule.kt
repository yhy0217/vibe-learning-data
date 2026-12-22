package com.faire.catalogs.bulk_products.settings

import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.BULK_IMAGE_MATCHER_BEHAVIOURS
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_STALE_RUN_SWEEPER_261207
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.READ_BULK_EXPORT_FROM_CATALOGS_261013
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.SHADOW_READ_BULK_EXPORT_FROM_CATALOGS_261022
import com.faire.proto.data.BulkImageMatcherBehaviour
import com.faire.proto.data.BulkImageMatcherBehaviour.Delivery
import com.faire.proto.data.BulkImageMatcherBehaviour.StatusBehaviour
import com.faire.proto.settings.SettingConfiguration.TerminationReason.EXPERIMENT_CONCLUDED_TREATMENT
import com.faire.settings.configuration.SettingConfigurationModule

internal object CatalogsBulkProductsSettingConfigurationModule :
    SettingConfigurationModule(CatalogsBulkProductsSetting) {
    override fun configureValues() {
        setting(ENABLE_STALE_RUN_SWEEPER_261207) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) {
            staging {
                segments {
                    testSegment("control") { directValue { false } }
                    testSegment("treatment") { directValue { true } }
                    default { directValue { true } }
                }
            }
            production {
                segments {
                    testSegment("manual-treatment") { directValue { true } }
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

        setting(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113) {
            staging {
                segments {
                    testSegment("control") { directValue { false } }
                    testSegment("treatment") { directValue { true } }
                    testSegment("override-control") { directValue { false } }
                    testSegment("override-treatment") { directValue { true } }
                    // Holds the brands that use N41, so they get the N41 parser beta outside the A/B test.
                    // Brands are loaded into it as per-brand overrides.
                    testSegment("n41-brands") { directValue { true } }
                    default { directValue { true } }
                }
            }
            production {
                segments {
                    testSegment("override-control") { directValue { false } }
                    testSegment("override-treatment") { directValue { true } }
                    // Holds the brands that use N41, so they get the N41 parser beta outside the A/B test.
                    // Brands are loaded into it as per-brand overrides.
                    testSegment("n41-brands") { directValue { true } }
                    default {
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                            treatmentRatio = FIFTY_PERCENT
                        }
                    }
                }
            }
        }

        setting(BULK_IMAGE_MATCHER_BEHAVIOURS) {
            val attachAndKeepTemplate = BulkImageMatcherBehaviour(
                delivery = Delivery.ATTACH,
                statusBehaviour = StatusBehaviour.KEEP_TEMPLATE,
            )
            val allMatchersAttachAndKeepTemplate = BulkImageMatcher.entries.associate {
                it.name to attachAndKeepTemplate
            }
            staging { singleValue { allMatchersAttachAndKeepTemplate } }
            production { singleValue { allMatchersAttachAndKeepTemplate } }
        }

        setting(READ_BULK_EXPORT_FROM_CATALOGS_261013) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }

        setting(SHADOW_READ_BULK_EXPORT_FROM_CATALOGS_261022) {
            staging { singleValue { true } }
            production { singleValue { false } }
        }
    }
}
