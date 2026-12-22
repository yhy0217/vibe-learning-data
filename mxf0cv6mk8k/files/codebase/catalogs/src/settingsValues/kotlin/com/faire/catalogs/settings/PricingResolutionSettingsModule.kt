package com.faire.catalogs.settings

import com.faire.catalogs.settings.PricingResolutionSettings.BRAND_PRICING_ISSUE_COOLDOWN_PRUNE_MAX_PER_RUN
import com.faire.catalogs.settings.PricingResolutionSettings.BRAND_PRICING_ISSUE_COOLDOWN_PRUNING_ENABLED
import com.faire.catalogs.settings.PricingResolutionSettings.BRAND_PRICING_ISSUE_CYCLE_CLOSE_MODE
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_POST_DEADLINE_NUDGE_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_REMINDER_FIRST_DAYS_BEFORE_DEADLINE
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_RESOLUTION_DEADLINE_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.MISPRICING_ISSUE_STALENESS_ENABLED
import com.faire.catalogs.settings.PricingResolutionSettings.MISPRICING_ISSUE_STALE_MAX_PER_RUN
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_APPEAL_DECISION_EMAIL_LOOKBACK_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_ENFORCEMENT_DEADLINE_EXTENSIONS_ENABLED_261019
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_ENFORCEMENT_EMAIL_CAP_MONTHS
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_ENFORCEMENT_STORED_DEADLINES_ENABLED_261013
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_RECURRING_REMINDER_ENABLED
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_RECURRING_REMINDER_FRESHNESS_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.OVERPRICE_TO_UNDERPRICE_COOLDOWN_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.PENDING_PRICE_LOOKBACK_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.PRICING_DOWNRANK_BAD_RUN_MAX_CHANGED_PRODUCTS
import com.faire.catalogs.settings.PricingResolutionSettings.PRICING_DOWNRANK_BAD_RUN_MAX_CHANGE_PERCENT
import com.faire.catalogs.settings.PricingResolutionSettings.PRICING_DOWNRANK_BAD_RUN_MAX_INITIAL_ACTIVE_PRODUCTS
import com.faire.catalogs.settings.PricingResolutionSettings.PRICING_DOWNRANK_BAD_RUN_MIN_BASELINE_FOR_PERCENT_GUARD
import com.faire.catalogs.settings.PricingResolutionSettings.PRICING_DOWNRANK_SHADOW_PINNED_UTC_HOUR
import com.faire.catalogs.settings.PricingResolutionSettings.PRICING_DOWNRANK_SYNC_MODE
import com.faire.catalogs.settings.PricingResolutionSettings.UNDERPRICED_OUTREACH_CAP_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.UNDERPRICED_OUTREACH_REMINDER_OFFSET_DAYS
import com.faire.proto.catalogs.pricing_parity.downrank.PricingDownrankSyncMode
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpBatchCycleCloseMode
import com.faire.settings.configuration.SettingConfigurationModule

internal object PricingResolutionSettingsModule : SettingConfigurationModule(PricingResolutionSettings) {
    override fun configureValues() {
        setting(EGREGIOUS_REMINDER_FIRST_DAYS_BEFORE_DEADLINE) {
            staging { singleValue { 8L } }
            production { singleValue { 4L } }
        }

        setting(EGREGIOUS_RESOLUTION_DEADLINE_DAYS) {
            staging { singleValue { 8L } }
            production { singleValue { 8L } }
        }

        setting(EGREGIOUS_POST_DEADLINE_NUDGE_DAYS) {
            staging { singleValue { 14L } }
            production { singleValue { 14L } }
        }

        setting(PENDING_PRICE_LOOKBACK_DAYS) {
            staging { singleValue { 30L } }
            production { singleValue { 30L } }
        }

        setting(MISPRICING_ISSUE_STALENESS_ENABLED) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(MISPRICING_ISSUE_STALE_MAX_PER_RUN) {
            staging { singleValue { 2000L } }
            production { singleValue { 2000L } }
        }

        setting(BRAND_PRICING_ISSUE_COOLDOWN_PRUNING_ENABLED) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(BRAND_PRICING_ISSUE_COOLDOWN_PRUNE_MAX_PER_RUN) {
            staging { singleValue { 1000L } }
            production { singleValue { 1000L } }
        }

        setting(MSRP_ENFORCEMENT_EMAIL_CAP_MONTHS) {
            staging { singleValue { 2L } }
            production { singleValue { 2L } }
        }

        setting(MSRP_RECURRING_REMINDER_ENABLED) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(MSRP_RECURRING_REMINDER_FRESHNESS_DAYS) {
            staging { singleValue { 0L } }
            production { singleValue { 30L } }
        }

        setting(MSRP_APPEAL_DECISION_EMAIL_LOOKBACK_DAYS) {
            staging { singleValue { 1L } }
            production { singleValue { 1L } }
        }

        setting(UNDERPRICED_OUTREACH_CAP_DAYS) {
            staging { singleValue { 60L } }
            production { singleValue { 60L } }
        }

        setting(OVERPRICE_TO_UNDERPRICE_COOLDOWN_DAYS) {
            staging { singleValue { 30L } }
            production { singleValue { 30L } }
        }

        setting(UNDERPRICED_OUTREACH_REMINDER_OFFSET_DAYS) {
            staging { singleValue { 7L } }
            production { singleValue { 7L } }
        }

        setting(MSRP_ENFORCEMENT_STORED_DEADLINES_ENABLED_261013) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(BRAND_PRICING_ISSUE_CYCLE_CLOSE_MODE) {
            staging { singleValue { MsrpBatchCycleCloseMode.MSRP_BATCH_CYCLE_CLOSE_MODE_ON } }
            production { singleValue { MsrpBatchCycleCloseMode.MSRP_BATCH_CYCLE_CLOSE_MODE_ON } }
        }

        setting(MSRP_ENFORCEMENT_DEADLINE_EXTENSIONS_ENABLED_261019) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(PRICING_DOWNRANK_SYNC_MODE) {
            staging { singleValue { PricingDownrankSyncMode.PRICING_DOWNRANK_SYNC_MODE_WRITE } }
            production { singleValue { PricingDownrankSyncMode.PRICING_DOWNRANK_SYNC_MODE_SHADOW } }
        }

        setting(PRICING_DOWNRANK_BAD_RUN_MAX_CHANGED_PRODUCTS) {
            staging { singleValue { 500L } }
            production { singleValue { 500L } }
        }

        setting(PRICING_DOWNRANK_BAD_RUN_MAX_CHANGE_PERCENT) {
            staging { singleValue { 50L } }
            production { singleValue { 50L } }
        }

        setting(PRICING_DOWNRANK_BAD_RUN_MIN_BASELINE_FOR_PERCENT_GUARD) {
            staging { singleValue { 20L } }
            production { singleValue { 20L } }
        }

        setting(PRICING_DOWNRANK_BAD_RUN_MAX_INITIAL_ACTIVE_PRODUCTS) {
            staging { singleValue { 2500L } }
            production { singleValue { 2500L } }
        }

        setting(PRICING_DOWNRANK_SHADOW_PINNED_UTC_HOUR) {
            staging { singleValue { 0L } }
            production { singleValue { 0L } }
        }
    }
}
