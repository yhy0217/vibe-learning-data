package com.faire.product_based_collections

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.ExperimentSetting
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.BRAND_ANDROID
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.BRAND_IOS
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.BRAND_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_ANDROID
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_IOS
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object ProductBasedCollectionSettings : ObjectSettingsCollectionDefinition(ProductArea.CORE_COLLECTIONS) {

    val ENABLE_MULTIPLE_COLLECTION_FREE_DISPLAYS_260902:
        FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
            identifierType = SettingIdentifierType.BrandToken,
            docs = """
                Allows a brand to activate free-display promotions on multiple product-based collections.
                Brand Portal and the Collections backend must evaluate this same brand-scoped setting. Cart
                compatibility is intentionally ungated so existing offers remain redeemable if rollout pauses.
                Analysis: https://app.notion.com/p/faire/Free-Displays-for-Multiple-Collections-3cf2efb5c25a80a6b760dc3481a6c370
            """.trimIndent(),
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2027-03-02",
            exposeToPages = exposeToPages(PUBLIC, BRAND_WEB),
        )

    val ENABLE_BULK_ADD_PRODUCTS_TO_COLLECTIONS_261117:
        ExperimentSetting<Boolean, Token<BRAND>> by experiment(
            identifierType = SettingIdentifierType.BrandToken,
            docs = """
                Gates bulk adding products to a product-based collection from an uploaded file of SKUs or
                product tokens, in Brand Portal and the brand apps. Keyed on brand_token so every user on a
                brand sees the same experience.
                PRD: https://app.notion.com/p/faire/Bulk-add-products-to-collections-4062efb5c25a81e39bf6d89bf1811aa5
            """.trimIndent(),
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2027-05-17",
            exposeToPages = exposeToPages(PUBLIC, BRAND_WEB, BRAND_IOS, BRAND_ANDROID),
        )

    val ENABLE_RETAILER_COLLECTION_PAGINATION_260917:
        FeatureToggleSetting<Boolean, SessionData> by featureToggle(
            identifierType = SettingIdentifierType.RetailerTokenOrLoggedOutSessionToken,
            docs = """
                Enables pagination on GET /api/product-based-collections/{token}/retailer via the pageNumber
                query parameter and PaginationData on the response. Feature toggle only, not a DNH experiment.
                Analysis: https://app.notion.com/p/faire/Paginated-Retailer-Collection-API-3dd2efb5c25a803bae1dce6e1c6b15dc
            """.trimIndent(),
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2026-12-17",
            productArea = ProductArea.COLLECTIONS_RETAILER_DISPLAY,
            exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID),
        )

    val ENABLE_HTTP_CACHE_BRAND_COLLECTIONS_METADATA_261119:
        ExperimentSetting<Boolean, SessionData> by experiment(
            identifierType = SettingIdentifierType.RetailerTokenOrLoggedOutSessionToken,
            docs = """
                When true, GET /api/brand/{brand_token}/published-product-collection-metadata responds with
                Cache-Control: private, max-age=180 to the Retailer iOS app. Other clients and impersonated or
                delegated sessions are never assigned. Employees in their own session are assigned like any other
                retailer session so the behavior can be tested internally.
                Design: https://app.notion.com/p/41d2efb5c25a8199b38fe14d885a6cde
            """.trimIndent(),
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2027-05-19",
            productArea = ProductArea.COLLECTIONS_RETAILER_DISPLAY,
        )

    val PRODUCT_BASED_COLLECTION_ITEMS_DEFAULT_PAGE_SIZE: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        The default number of items to display in a product based collection when a page size is not passed.
        """.trimMargin(),
        defaultValue = 50,
        productArea = ProductArea.CATALOG_VERIFICATION, // product area of the team that owns the setting
    )

    val LARGE_COLLECTION_PRODUCT_CACHE_THRESHOLD: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        When a product based collection has more than this many active items, products are loaded from the wire cache
        instead of the wire adapter.
        """.trimMargin(),
        defaultValue = 200,
        productArea = ProductArea.CORE_COLLECTIONS,
    )
}
