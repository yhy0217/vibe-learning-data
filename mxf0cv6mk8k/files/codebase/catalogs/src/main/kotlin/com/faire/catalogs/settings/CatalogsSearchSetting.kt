package com.faire.catalogs.settings

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.ServiceSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition
import com.faire.settings.types.DurationValue

object CatalogsSearchSetting : ObjectSettingsCollectionDefinition(ProductArea.BRAND_PORTAL_SEARCH) {
    val CATALOGS_ELASTICSEARCH_PRODUCTS_INDEX_PRIMARIES_COUNT: ServiceSetting<Int> by serviceConfiguration(
        docs = "The number of shards for the product index",
        defaultValue = 10,
    )

    val CATALOGS_ELASTICSEARCH_PRODUCTS_INDEX_REPLICAS_COUNT: ServiceSetting<Int> by serviceConfiguration(
        docs = "The number of replicas for the product index in each Elasticsearch cluster",
        defaultValue = 1,
    )

    val CATALOGS_ELASTICSEARCH_DEFAULT_QUERY_TIMEOUT: ServiceSetting<DurationValue> by serviceConfiguration(
        docs = "The timeout for Elasticsearch queries in milliseconds",
        defaultValue = DurationValue.ofMillis(4000),
    )

    val ENABLE_CATALOGS_SEARCH_GRANULAR_TEST_ROLLOUT_260424: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = SettingIdentifierType.BrandToken,
        docs = "Testing-only setting to validate GRANULAR rollout strategy behavior in production.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-10-24",
        productArea = ProductArea.BRAND_PORTAL_SEARCH,
    )

    val ENABLE_FIND_ELIGIBLE_SKU_FALLBACK_260610: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = SettingIdentifierType.BrandToken,
        docs = """
            When enabled, the find-eligible product API falls back to looking up a product by SKU
            (option brandCode) when the scanned value does not match any GTIN for the brand. Lets
            the iOS Brand app invoicing barcode scanner work for brands that print SKU barcodes
            instead of GTIN barcodes. Slack: #pod-shipping (2026-06-10).
        """.trimIndent(),
        defaultValue = false,
        // Default to ON in tests to exercise the post-rollout target behavior; integration tests that
        // need the OFF behavior flip it explicitly via SettingsMutator.
        defaultTestValue = true,
        notifyAfter = "2026-12-10",
        productArea = ProductArea.BRAND_PORTAL_SEARCH,
    )

    val ENABLE_PRODUCT_SELECTION_EXPORT_261217: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = SettingIdentifierType.BrandToken,
        docs = """
            Kill switch for exporting a product selection from the redesigned Brand Portal products page. When
            off, resolving a selection's product tokens for Export is rejected. CG-7119.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-06-17",
        productArea = ProductArea.BRAND_PORTAL_SEARCH,
    )
}
