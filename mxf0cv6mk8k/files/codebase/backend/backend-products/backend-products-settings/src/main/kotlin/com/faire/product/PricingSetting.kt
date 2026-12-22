// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.BRAND_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PRIVATE
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object PricingSetting : ObjectSettingsCollectionDefinition(ProductArea.BRAND_PRICING) {
    val PRICING_PARITY_WHOLESALE_PRICE_CHANGE_REMINDER_LIMIT_BPS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        defaultValue = 500L,
        docs = "Configuration for the percentage limit of increasing wholesale price before seeing reminder banners",
        productArea = ProductArea.BRAND_PRICING,
        exposeToPages = exposeToPages(PUBLIC, BRAND_WEB),
    )

    val PRICING_PARITY_RESOLUTION_DELIST_INTERVAL_DAYS_220727: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        defaultValue = 14,
        docs = "Configuration for the number of days a brand has to resolve violations before delisting",
        productArea = ProductArea.BRAND_PRICING,
        exposeToPages = exposeToPages(PUBLIC, BRAND_WEB),
    )

    val PRICING_PARITY_RESOLUTION_DELIST_RANDOM_ADDON_DAYS_230517: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        defaultValue = 1,
        docs = "Configuration for the upper limit of number of days to random add to delist deadline",
        productArea = ProductArea.BRAND_PRICING,
    )

    val PRICING_PARITY_REPORTS_SLACK_CHANNEL: ConfigurationSetting<String, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Setting to control which slack channel pricing parity reports go into.",
        defaultValue = "#pricing-parity-reports",
        exposeToPages = exposeToPages(PRIVATE),
    )

    val PRICING_PARITY_REMINDER_DELAY_220928: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        defaultValue = 7,
        docs = "Configuration for the number of days we wait before showing the proactive pricing parity banner again",
        productArea = ProductArea.BRAND_PRICING,
        exposeToPages = exposeToPages(PUBLIC, BRAND_WEB),
    )

    val PRICING_REVIEW_GRACE_PERIOD_IN_MINUTES_221116: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        defaultValue = 60,
        docs = "Configuration for the grace period since an initial review is started that the product is available to " +
            "be re-assigned to another reviewer.",
        productArea = ProductArea.PRICING_PARITY,
        exposeToPages = exposeToPages(PUBLIC),
    )

    val PRICING_REVIEW_PRODUCTS_BULK_SIZE_221117: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        defaultValue = 10,
        docs = "Configuration for the number of products to show to a reviewer in the pricing resolution queue.",
        productArea = ProductArea.PRICING_PARITY,
        exposeToPages = exposeToPages(PUBLIC),
    )

    val PRICING_REVIEW_PRODUCTS_SELECTED_FOR_QA_PERCENTAGE_221128: ConfigurationSetting<Double, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        defaultValue = 20.0,
        docs = "Configuration for the percentage amount of pricing review products per audit will be moved to QA review.",
        productArea = ProductArea.PRICING_PARITY,
        exposeToPages = exposeToPages(PUBLIC),
    )

    val PRICING_REVIEW_PRODUCTS_IN_DIRECT_AUDIT_SELECTED_FOR_QA_PERCENTAGE:
        ConfigurationSetting<Double, Unit> by configuration(
            identifierType = SettingIdentifierType.NoIdentifier,
            defaultValue = 40.0,
            docs = "Configuration for the percentage amount of pricing review products per direct audit that will be " +
                "moved to QA review.",
            productArea = ProductArea.PRICING_PARITY,
            exposeToPages = exposeToPages(PRIVATE),
        )

    val PRICING_EDITOR_PAGE_SIZE_220105: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        defaultValue = 10,
        docs = "Configuration for the number of products to show per page in the pricing editor.",
        productArea = ProductArea.PRICING_PARITY,
        exposeToPages = exposeToPages(PUBLIC),
    )

    val VIOLATION_THRESHOLD_BPS_TO_TRIGGER_REVIEW_OF_SECOND_BATCH:
        ConfigurationSetting<Long, Unit> by configuration(
            identifierType = SettingIdentifierType.NoIdentifier,
            defaultValue = 500L,
            docs = """
            Configuration for the threshold in BPS to trigger review of second batch. If the number of pricing review
            products in the first batch indicating a violation divided by the total number in batch group 1 is greater
            than the threshold, the second batch of products will be made available for review
          """,
            productArea = ProductArea.PRICING_PARITY,
        )
}
