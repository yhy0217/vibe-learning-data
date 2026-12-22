package com.faire.catalogs.products.settings

import com.faire.catalogs.products.settings.CatalogsProductsSetting.BACK_IN_STOCK_NOTIFICATION_WORK_CLAIM_LEASES
import com.faire.catalogs.products.settings.CatalogsProductsSetting.BACK_IN_STOCK_NOTIFICATION_WORK_HANDLER_CONCURRENCY
import com.faire.catalogs.products.settings.CatalogsProductsSetting.ENABLE_BOOK_ADULT_LLM_FALLBACK_BACKFILL_261016
import com.faire.catalogs.products.settings.CatalogsProductsSetting.ENABLE_EXTERNAL_API_TAXONOMY_TYPE_PREDICTION_261126
import com.faire.catalogs.products.settings.CatalogsProductsSetting.ENABLE_PRODUCT_OPTION_DORMANT_STATUS_260819
import com.faire.catalogs.products.settings.CatalogsProductsSetting.ENABLE_REJECTING_UNDOWNLOADABLE_IMAGE_URLS_261104
import com.faire.catalogs.products.settings.CatalogsProductsSetting.ENABLE_STABLE_PRODUCT_IMAGE_IDEMPOTENCE_TOKENS_261112
import com.faire.catalogs.products.settings.CatalogsProductsSetting.EXCLUDE_DORMANT_FROM_OOS_NUDGES_260927
import com.faire.settings.configuration.SettingConfigurationModule
import com.faire.settings.dsl.RolloutPattern
import com.faire.settings.dsl.partialBooleanRollout

internal object CatalogsProductsSettingConfigurationModule : SettingConfigurationModule(CatalogsProductsSetting) {
    override fun configureValues() {
        setting(ENABLE_BOOK_ADULT_LLM_FALLBACK_BACKFILL_261016) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }
        setting(ENABLE_EXTERNAL_API_TAXONOMY_TYPE_PREDICTION_261126) {
            staging { singleValue { false } }
            production { singleValue { true } }
        }
        setting(ENABLE_PRODUCT_OPTION_DORMANT_STATUS_260819) {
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
        setting(ENABLE_REJECTING_UNDOWNLOADABLE_IMAGE_URLS_261104) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }
        setting(ENABLE_STABLE_PRODUCT_IMAGE_IDEMPOTENCE_TOKENS_261112) {
            staging { singleValue { true } }
            prerelease {
                partialBooleanRollout {
                    traffic = ONE_HUNDRED_PERCENT
                    rolloutStrategy(RolloutPattern.GRANULAR)
                }
            }
            production {
                partialBooleanRollout {
                    traffic = ONE_HUNDRED_PERCENT
                    rolloutStrategy(RolloutPattern.GRANULAR)
                }
            }
        }
        setting(EXCLUDE_DORMANT_FROM_OOS_NUDGES_260927) {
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
        // Each worker pod sweeps its owned leases' buckets serially, so the slowest pod bounds oldest-due age. At 25%
        // (2026-12-09), 8 leases on ~5-7 worker pods left some pods sweeping 64 of the 256 buckets (poll cycle p95
        // 19 s). 16 divides 256 evenly and never leaves a pod more buckets than 8 does. A full sweep still covers the
        // same 256 buckets, but shorter sweeps start sooner (up to one sweep per poll interval), so CRDB poll QPS can
        // rise. Must stay within 1..claimBuckets (256).
        setting(BACK_IN_STOCK_NOTIFICATION_WORK_CLAIM_LEASES) {
            staging { singleValue { 1 } }
            production { singleValue { 16 } }
        }

        // As of 2026-12-04, a peak poll leaves ~5 due rows per bucket, so 5 publishes them in about one round trip.
        // Clamped to 1..claimBatchSize (50); lower it to roll back.
        setting(BACK_IN_STOCK_NOTIFICATION_WORK_HANDLER_CONCURRENCY) {
            staging { singleValue { 1 } }
            production { singleValue { 5 } }
        }
    }
}
