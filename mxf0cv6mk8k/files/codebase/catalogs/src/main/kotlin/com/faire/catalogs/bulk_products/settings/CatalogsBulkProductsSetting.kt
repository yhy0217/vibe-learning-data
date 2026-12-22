package com.faire.catalogs.bulk_products.settings

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.proto.ProductArea.BULK_PRODUCT_UPLOAD
import com.faire.proto.data.BulkImageMatcherBehaviour
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.ExperimentSetting
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType.BrandToken
import com.faire.settings.definitions.SettingIdentifierType.NoIdentifier
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.BRAND_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object CatalogsBulkProductsSetting : ObjectSettingsCollectionDefinition(BULK_PRODUCT_UPLOAD) {
    val ENABLE_STALE_RUN_SWEEPER_261207: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = NoIdentifier,
        docs = "Enables hourly recovery of bulk uploads with no chunk progress for 24 hours.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-07",
    )

    val ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008: ExperimentSetting<Boolean, Token<BRAND>> by experiment(
        identifierType = BrandToken,
        docs = """
            Traffic-rollout experiment for Bulk Uploader Core Improvements.
            Treatment brands get validator loosening, consistency and business-logic validation,
            duplicate-name patch / auto-update, and Brand Portal report UX. Control stays on the
            legacy flow. Keyed on brand_token so every user on a brand sees the same mode.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-12-10",
        exposeToPages = exposeToPages(PUBLIC, BRAND_WEB),
    )

    val ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113: ExperimentSetting<Boolean, Token<BRAND>> by experiment(
        identifierType = BrandToken,
        docs = """
            Gates the changes of the LLM-based Bulk Upload & Actions project (bulk image upload fixes,
            image upload by SKU, and later milestones) so they can run as one XP.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-15",
        exposeToPages = exposeToPages(PUBLIC, BRAND_WEB),
    )

    val BULK_IMAGE_MATCHER_BEHAVIOURS: ConfigurationSetting<Map<String, BulkImageMatcherBehaviour>, Token<BRAND>>
        by configuration(
            identifierType = BrandToken,
            docs = """
                Per-matcher behaviour of bulk upload image matching, keyed by BulkImageMatcher.name.
                Delivery chooses whether a matched photo is attached (ATTACH) or only recorded (LOG_ONLY).
                Status chooses whether the product keeps the template's status (KEEP_TEMPLATE) or stays a
                draft (STAY_DRAFT). A missing key or an UNKNOWN field means LOG_ONLY and KEEP_TEMPLATE.
                Only read when ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113 is on for the brand.
            """.trimIndent(),
            defaultValue = mapOf(),
        )

    val READ_BULK_EXPORT_FROM_CATALOGS_261013: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = BrandToken,
        docs = "Gates bulk exports reading product pages from catalogs GetBrandProducts instead of monolith SQL.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-13",
    )

    val SHADOW_READ_BULK_EXPORT_FROM_CATALOGS_261022: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = BrandToken,
        docs = """
            Gates comparing the first page of SQL bulk exports with catalogs GetBrandProducts in the background.
            The export still reads from SQL; mismatches are only logged and counted by ShadowReadExecutor.
            Has no effect for brands with READ_BULK_EXPORT_FROM_CATALOGS_261013 on.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-22",
    )
}
