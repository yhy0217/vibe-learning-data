package com.faire.catalogs.settings

import com.faire.catalogs.settings.MsrpReviewSettings.ENABLE_MSRP_APPEAL_SUBMIT_FLOW_260728
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_APPEAL_APPROVAL_RESOLVED_THRESHOLD_PCT
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_APPEAL_PER_APPEAL_REVIEW_LIMIT
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_AUDIT_REVIEW_BYPASS_CONFIG
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_POST_APPEAL_COOLOFF_DAYS
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_POST_AUDIT_COOLOFF_DAYS
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_QA_INITIAL_REVIEW_SAMPLE_PCT
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_QA_UNFLAGGED_SAMPLE_PCT
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_REVIEW_ASSIGNMENT_GRACE_PERIOD_MINUTES
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_REVIEW_BATCH_SIZE
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_REVIEW_OUTPUT_DELAY_HOURS
import com.faire.catalogs.settings.MsrpReviewSettings.REQUIRE_AMAZON_BRAND_MATCH_OUTCOME_260914
import com.faire.catalogs.settings.MsrpReviewSettings.REQUIRE_AMAZON_SELLER_NAME_260916
import com.faire.settings.configuration.SettingConfigurationModule

internal object MsrpReviewSettingsModule : SettingConfigurationModule(MsrpReviewSettings) {
    override fun configureValues() {
        setting(ENABLE_MSRP_APPEAL_SUBMIT_FLOW_260728) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(REQUIRE_AMAZON_BRAND_MATCH_OUTCOME_260914) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(REQUIRE_AMAZON_SELLER_NAME_260916) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(MSRP_AUDIT_REVIEW_BYPASS_CONFIG) {
            staging { singleValue { MSRP_AUDIT_REVIEW_BYPASS_CONFIG.metadata.defaultValue } }
            production { singleValue { MSRP_AUDIT_REVIEW_BYPASS_CONFIG.metadata.defaultValue } }
        }

        setting(MSRP_REVIEW_BATCH_SIZE) {
            staging { singleValue { 10 } }
            production { singleValue { 10 } }
        }

        setting(MSRP_QA_INITIAL_REVIEW_SAMPLE_PCT) {
            staging { singleValue { 0.10 } }
            production { singleValue { 0.10 } }
        }

        setting(MSRP_QA_UNFLAGGED_SAMPLE_PCT) {
            staging { singleValue { 0.01 } }
            production { singleValue { 0.01 } }
        }

        setting(MSRP_REVIEW_OUTPUT_DELAY_HOURS) {
            staging { singleValue { 0 } }
            production { singleValue { 24 } }
        }

        setting(MSRP_REVIEW_ASSIGNMENT_GRACE_PERIOD_MINUTES) {
            staging { singleValue { 60 } }
            production { singleValue { 60 } }
        }

        setting(MSRP_APPEAL_PER_APPEAL_REVIEW_LIMIT) {
            staging { singleValue { 10 } }
            production { singleValue { 10 } }
        }

        setting(MSRP_APPEAL_APPROVAL_RESOLVED_THRESHOLD_PCT) {
            staging { singleValue { 0.70 } }
            production { singleValue { 0.70 } }
        }

        setting(MSRP_POST_APPEAL_COOLOFF_DAYS) {
            staging { singleValue { 0 } }
            production { singleValue { 0 } }
        }

        setting(MSRP_POST_AUDIT_COOLOFF_DAYS) {
            staging { singleValue { 60 } }
            production { singleValue { 60 } }
        }
    }
}
