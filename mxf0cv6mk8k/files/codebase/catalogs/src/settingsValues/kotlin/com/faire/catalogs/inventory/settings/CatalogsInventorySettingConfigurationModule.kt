package com.faire.catalogs.inventory.settings

import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.BRAND_INVENTORY_PREORDER_TAB_ENABLED_260408
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.BRAND_INVENTORY_RETURN_DRAFT_OPTIONS_260421
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.BRAND_INVENTORY_UNPUBLISHED_TAB_ENABLED_260820
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.BULK_ON_HAND_INVENTORY_UPDATE_BACKGROUND_ROW_THRESHOLD
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_ALERTS_ENABLED_261006
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_ALERT_BRAND_PUSH_CAP_MINUTES
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_ALERT_PUSH_DELIVERY_ENABLED_261204
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_ALERT_PUSH_XP_261006
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_ALERT_PUSH_XP_CUTOVER_EPOCH_MILLIS
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_ALERT_TARGET_STATUSES
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_BRAND_FAN_OUT_PAGE_SIZE
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_FBF_LOW_STOCK_DAYS_OF_SUPPLY_THRESHOLD
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_FORECAST_DOS_ENABLED_260817
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_FORECAST_DOS_SHADOW_SAMPLE_RATE
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_INLINE_RECOMPUTE_BULK_THRESHOLD
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_LOW_STOCK_DAYS_OF_SUPPLY_THRESHOLD
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_LOW_STOCK_MIN_UNITS_SOLD_30D
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_LOW_STOCK_MIN_UNITS_SOLD_90D
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_OPTION_RECOMPUTE_DELAY_SECONDS
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_PRODUCT_RECOMPUTE_DELAY_SECONDS
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_SELLING_FAST_MIN_UNITS_SOLD_30D
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_SELLING_FAST_VELOCITY_RATIO
import com.faire.proto.settings.SettingConfiguration.TerminationReason.EXPERIMENT_CONCLUDED_TREATMENT
import com.faire.settings.configuration.SettingConfigurationModule
import com.faire.settings.dsl.RolloutPattern

internal object CatalogsInventorySettingConfigurationModule : SettingConfigurationModule(CatalogsInventorySetting) {
    override fun configureValues() {
        setting(BULK_ON_HAND_INVENTORY_UPDATE_BACKGROUND_ROW_THRESHOLD) {
            productionAndStaging { singleValue { 1000 } }
        }

        setting(INVENTORY_ALERTS_ENABLED_261006) {
            staging {
                segments {
                    testSegment("pilot") { directValue { true } }
                    default { directValue { true } }
                }
            }
            production {
                segments {
                    testSegment("pilot") { directValue { true } }
                    default { directValue { true } }
                }
            }
        }

        setting(INVENTORY_ALERT_TARGET_STATUSES) {
            productionAndStaging { singleValue { listOf(ProductInventoryStatus.OUT_OF_STOCK.name) } }
        }

        setting(INVENTORY_ALERT_BRAND_PUSH_CAP_MINUTES) {
            productionAndStaging { singleValue { 1440L } }
        }

        setting(INVENTORY_ALERT_PUSH_XP_261006) {
            staging {
                segments {
                    testSegment("control") { directValue { false } }
                    testSegment("treatment") { directValue { true } }
                    default {
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ONE_HUNDRED_PERCENT
                            treatmentRatio = FIFTY_PERCENT
                        }
                    }
                }
            }
            production { singleValue { true } }
        }

        setting(INVENTORY_ALERT_PUSH_DELIVERY_ENABLED_261204) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(INVENTORY_ALERT_PUSH_XP_CUTOVER_EPOCH_MILLIS) {
            productionAndStaging { singleValue { 0L } }
        }

        setting(INVENTORY_SIGNAL_OPTION_RECOMPUTE_DELAY_SECONDS) {
            staging { singleValue { 10 } }
            production { singleValue { 10 } }
        }

        setting(INVENTORY_SIGNAL_PRODUCT_RECOMPUTE_DELAY_SECONDS) {
            staging { singleValue { 10 } }
            production { singleValue { 10 } }
        }

        setting(INVENTORY_SIGNAL_BRAND_FAN_OUT_PAGE_SIZE) {
            productionAndStaging { singleValue { 50 } }
        }

        setting(INVENTORY_SIGNAL_INLINE_RECOMPUTE_BULK_THRESHOLD) {
            productionAndStaging { singleValue { 50 } }
        }

        setting(BRAND_INVENTORY_PREORDER_TAB_ENABLED_260408) {
            staging {
                segments {
                    testSegment("testing") { directValue { true } }
                    default { directValue { false } }
                }
            }
            production {
                segments {
                    default { directValue { false } }
                }
            }
        }

        setting(BRAND_INVENTORY_RETURN_DRAFT_OPTIONS_260421) {
            staging {
                segments {
                    default { directValue { false } }
                }
            }
            production {
                segments {
                    default { directValue { false } }
                }
            }
        }

        setting(BRAND_INVENTORY_UNPUBLISHED_TAB_ENABLED_260820) {
            staging {
                segments {
                    testSegment("testing") { directValue { true } }
                    default { directValue { false } }
                }
            }
            production {
                segments {
                    default {
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ONE_HUNDRED_PERCENT
                            treatmentRatio = ONE_HUNDRED_PERCENT
                            ending = EXPERIMENT_CONCLUDED_TREATMENT
                            rolloutStrategy(RolloutPattern.STANDARD)
                        }
                    }
                }
            }
        }

        setting(INVENTORY_SIGNAL_LOW_STOCK_DAYS_OF_SUPPLY_THRESHOLD) {
            staging { singleValue { 14.0 } }
            production { singleValue { 14.0 } }
        }

        setting(INVENTORY_SIGNAL_FBF_LOW_STOCK_DAYS_OF_SUPPLY_THRESHOLD) {
            staging { singleValue { 56 } }
            production { singleValue { 56 } }
        }

        setting(INVENTORY_SIGNAL_LOW_STOCK_MIN_UNITS_SOLD_30D) {
            staging { singleValue { 30L } }
            production { singleValue { 30L } }
        }

        setting(INVENTORY_SIGNAL_LOW_STOCK_MIN_UNITS_SOLD_90D) {
            staging { singleValue { 15L } }
            production { singleValue { 15L } }
        }

        setting(INVENTORY_SIGNAL_SELLING_FAST_MIN_UNITS_SOLD_30D) {
            staging { singleValue { 30L } }
            production { singleValue { 30L } }
        }

        setting(INVENTORY_SIGNAL_SELLING_FAST_VELOCITY_RATIO) {
            staging { singleValue { 1.25 } }
            production { singleValue { 1.25 } }
        }

        setting(INVENTORY_SIGNAL_FORECAST_DOS_ENABLED_260817) {
            staging { singleValue { true } }
            // Prerelease inherits this deliberately: SettingEnvironmentCollector
            // falls PRERELEASE back to the production value when it has no block
            // of its own, so one flip covers both and an explicit prerelease
            // block here would only be a second place to forget to update.
            production { singleValue { true } }
        }

        setting(INVENTORY_SIGNAL_FORECAST_DOS_SHADOW_SAMPLE_RATE) {
            staging { singleValue { 0.001 } }
            staging2 { singleValue { 0.5 } }
            production { singleValue { 0.1 } }
        }
    }
}
