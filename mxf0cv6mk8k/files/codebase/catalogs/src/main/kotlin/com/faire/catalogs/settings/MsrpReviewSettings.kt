package com.faire.catalogs.settings

import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.proto.pricing_parity.msrp_review.MsrpAuditReviewBypassConfig
import com.faire.proto.pricing_parity.msrp_review.MsrpInitialReviewFixedBypassPolicy
import com.faire.proto.pricing_parity.msrp_review.MsrpQaReviewFixedBypassPolicy
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.ADMIN_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object MsrpReviewSettings : ObjectSettingsCollectionDefinition(ProductArea.PRICING_PARITY) {
    val ENABLE_MSRP_APPEAL_SUBMIT_FLOW_260728: FeatureToggleSetting<Boolean, SessionData> by featureToggle(
        identifierType = SettingIdentifierType.SessionToken,
        docs = "Gates the consolidated MSRP appeal submit flow (submit-appeal-audit endpoint plus the new " +
            "single-call agent UI). Read per-session for staged rollout.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-11-01",
        exposeToPages = exposeToPages(PUBLIC, ADMIN_WEB),
    )

    val REQUIRE_AMAZON_BRAND_MATCH_OUTCOME_260914: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "When true, Initial, QA, and Senior Review (ops-edit) submissions require a Brand Match " +
            "outcome on Amazon-sourced items that persist a review decision. The Brand Match UI has " +
            "shipped (frontend#84323 BrandMatchCell), so this is on for launch. Persistence and serving " +
            "stay active regardless of this flag.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-14",
    )

    val REQUIRE_AMAZON_SELLER_NAME_260916: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "When true, Initial, QA, and Senior Review (ops-edit) submissions require a non-blank " +
            "Seller Name on Amazon-sourced items that persist a review decision. The Seller Name UI has " +
            "shipped (frontend#85836 SellerNameCell), so this is on for launch. Persistence and serving " +
            "stay active regardless of this flag.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-16",
    )

    val MSRP_AUDIT_REVIEW_BYPASS_CONFIG: ConfigurationSetting<MsrpAuditReviewBypassConfig, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Tunable thresholds for the MSRP audit review bypass feature. Controls how many items are " +
            "presented for manual review during initial and QA review, and the match/mismatch counts required " +
            "to auto-verify or auto-reject the remaining unreviewed items in an audit.",
        defaultValue = MsrpAuditReviewBypassConfig(
            initialReviewFixedPolicy = MsrpInitialReviewFixedBypassPolicy(
                manualReviewSampleSize = 18,
                autoVerifyMatchThreshold = 18,
                autoRejectMismatchThreshold = 18,
            ),
            qaReviewFixedPolicy = MsrpQaReviewFixedBypassPolicy(
                manualReviewSampleSize = 5,
            ),
        ),
    )

    val MSRP_REVIEW_BATCH_SIZE: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Maximum items handed to one agent per assignment in both the Initial Review and QA Review " +
            "queues. Bounds reviewer-side load per visit regardless of how large the underlying audit is.",
        defaultValue = 10,
    )

    val MSRP_QA_INITIAL_REVIEW_SAMPLE_PCT: ConfigurationSetting<Double, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Share of an audit's reviewed items sampled into QA after Initial Review completes. Drives the " +
            "reviewer-accuracy metric; sampled items block audit advancement until QA is done.",
        defaultValue = 0.10,
    )

    val MSRP_QA_UNFLAGGED_SAMPLE_PCT: ConfigurationSetting<Double, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Share of MSRP violations not flagged for review, but are reviewed by QA anyways to determine " +
            "accuracy of DS sourced violations.",
        defaultValue = 0.01,
    )

    val MSRP_REVIEW_OUTPUT_DELAY_HOURS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Cool-off between an audit reaching Reviews Completed and the writeback running. Gives MOps a " +
            "window to pause an audit before agent decisions propagate to product_universe_product_option_prices.",
        defaultValue = 24,
    )

    val MSRP_REVIEW_ASSIGNMENT_GRACE_PERIOD_MINUTES: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "TTL on the soft lock placed when items are assigned to an agent. Once exceeded, the items " +
            "become eligible for re-assignment to another agent on the next claim call, and late submissions " +
            "from the original agent are rejected.",
        defaultValue = 60,
    )

    val MSRP_APPEAL_PER_APPEAL_REVIEW_LIMIT: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Maximum number of source URLs a brand can provide for their corresponding appealed products, " +
            "which agents need to review.",
        defaultValue = 10,
    )

    val MSRP_APPEAL_APPROVAL_RESOLVED_THRESHOLD_PCT: ConfigurationSetting<Double, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Minimum share of accepted options (among those the brand provided URLs for) required for " +
            "submit-appeal-audit to derive an APPROVED appeal-level decision. Below the threshold the " +
            "appeal is REJECTED.",
        defaultValue = 0.70,
    )

    val MSRP_POST_APPEAL_COOLOFF_DAYS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Days a brand is excluded from new MSRP audits after an approved appeal. Resolved locally " +
            "against msrp_review_audit_appeals in the refresh task's eligibility filter. Defaulted to 0 for " +
            "v1; tunable without a code change once MOps lands on a number.",
        defaultValue = 0,
    )

    val MSRP_POST_AUDIT_COOLOFF_DAYS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Number of days a brand is excluded from new MSRP review audits after its most recent audit was " +
            "handed off to the brand.",
        defaultValue = 0,
    )
}
