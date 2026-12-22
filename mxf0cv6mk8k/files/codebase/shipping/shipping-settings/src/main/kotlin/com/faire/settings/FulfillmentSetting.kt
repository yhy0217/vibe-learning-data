package com.faire.settings

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.proto.ProductArea.FULFILLED_BY_FAIRE
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object FulfillmentSetting : ObjectSettingsCollectionDefinition(FULFILLED_BY_FAIRE) {
    val FULFILLMENT_ENQUEUE_PUSH_PRODUCTS_BATCH_SIZE: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "The number of products to process in each FulfillmentPushProductsJob.",
        defaultValue = 125,
    )

    val FBF_TOKEN_REFRESH_THRESHOLD_DAYS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Number of days before refresh token expiration to trigger proactive refresh.",
        defaultValue = 10,
    )

    val ENABLE_SHIPBOB_AI_CUSTOMS_DESCRIPTION_SUMMARIZATION_260402: FeatureToggleSetting<Boolean, Token<TokenType.BRAND>> by featureToggle(
        identifierType = SettingIdentifierType.BrandToken,
        docs = "Enable AI summarization for ShipBob customs descriptions that exceed the ShipBob character limit.",
        notifyAfter = "2027-02-15",
        defaultValue = false,
        defaultTestValue = true,
    )

    val DISABLE_SHIPBOB_BARCODE_SYNC_260410: FeatureToggleSetting<Boolean, Token<TokenType.BRAND>> by featureToggle(
        identifierType = SettingIdentifierType.BrandToken,
        docs = "Disable sending barcode values to ShipBob for selected brands.",
        notifyAfter = "2027-01-05",
        defaultValue = false,
        defaultTestValue = true,
    )

    val DISABLE_SHIPBOB_TESTER_BARCODE_SYNC_260817: FeatureToggleSetting<Boolean, Token<TokenType.BRAND>> by featureToggle(
        identifierType = SettingIdentifierType.BrandToken,
        docs = "Stop sending tester barcode values to ShipBob on product create and update so the brand owns " +
            "tester barcodes in ShipBob. Defaults on (true) for all brands; unenroll (false) only when Faire " +
            "should sync <barcode>-TESTER. defaultTestValue matches defaultValue so SettingTester tests mirror " +
            "production unless a brand is unenrolled. Listed in same_default_value_and_test_value_baseline.txt.",
        notifyAfter = "2027-02-17",
        defaultValue = true,
        defaultTestValue = true,
    )

    val ENABLE_FBF_SKIP_BUNDLE_INVENTORY_SYNC_260620: FeatureToggleSetting<Boolean, Token<TokenType.BRAND>> by featureToggle(
        identifierType = SettingIdentifierType.BrandToken,
        docs = "Skip ShipBob bundle products in the main native inventory sync so the 30-min sync never zeroes " +
            "bundle availability (bundle stock is reported as 0 by the vendor and computed separately).",
        notifyAfter = "2026-12-20",
        defaultValue = false,
        defaultTestValue = true,
    )

    val SHIPBOB_STUCK_ORDER_MINIMUM_AGE_HOURS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Minimum hours since a ShipBob fulfillment request was pushed before ShipbobReconcileStuckOrdersTask " +
            "treats it as stuck and publishes a reconcile job. Lower it temporarily to recover orders after a " +
            "ShipBob order.shipped webhook outage.",
        defaultValue = 120,
    )

    val ENABLE_SHIPBOB_BATCH_TRANSACTIONS_QUERY_260820: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "When enabled, fetch ShipBob shipping charges for many shipment IDs in one " +
            "transactions:query (plus Cursor pages) instead of one request per shipment. Used by " +
            "order.shipped webhooks and stuck-order reconciliation to reduce PAT rate-limit pressure.",
        notifyAfter = "2027-02-18",
        defaultValue = false,
        defaultTestValue = true,
    )

    val ENABLE_SHIPBOB_SHIPMENT_PUSH_261112: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Pause switch for the job that creates saved ShipBob boxes as FBF shipments. When off, the push " +
            "job and its 15-minute sweep do nothing and saved boxes wait, so nothing is lost.",
        notifyAfter = "2027-02-12",
        defaultValue = false,
        defaultTestValue = true,
    )

    val ENABLE_SHIPBOB_WEBHOOK_SAVES_BOXES_FOR_BRANDS_261202: FeatureToggleSetting<Boolean, Token<TokenType.BRAND>> by
        featureToggle(
            identifierType = SettingIdentifierType.BrandToken,
            docs = "When on for the brand, the ShipBob order.shipped webhook saves each box of a brand order with no " +
                "shipment yet, returns 200 and hands the boxes to the push job, instead of returning 400 until " +
                "ShipBob billing is available. Turning it off restores the billing lookup; saved boxes keep draining " +
                "through the push job. Batched fulfillment-order requests use " +
                "ENABLE_SHIPBOB_WEBHOOK_SAVES_BOXES_FOR_BATCHES_261202 instead.",
            notifyAfter = "2027-02-12",
            defaultValue = false,
            defaultTestValue = true,
        )

    val ENABLE_SHIPBOB_WEBHOOK_SAVES_BOXES_FOR_BATCHES_261202: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "When on, the ShipBob order.shipped webhook saves the boxes of batched fulfillment-order requests, " +
            "which have no single brand, and hands them to the push job instead of returning 400 until ShipBob " +
            "billing is available. Turning it off restores the billing lookup for batched requests.",
        notifyAfter = "2027-02-12",
        defaultValue = false,
        defaultTestValue = true,
    )

    val SHIPBOB_SOCKET_TIMEOUT_MS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Read and write socket timeout (ms) for ShipBob API requests. Controls how long OkHttp " +
            "waits between successive socket reads/writes before raising a timeout.",
        defaultValue = 20_000L,
    )

    val SHIPBOB_SOCKET_LONG_TIMEOUT_MS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Read and write socket timeout (ms) for ShipBob calls that can take longer than " +
            "SHIPBOB_SOCKET_TIMEOUT_MS allows, such as createOrder.",
        defaultValue = 60_000L,
    )

    // Recheck 2031-09-08: confirm the parent SMA channel is still live and these ids are still correct.
    val SHIPBOB_PARENT_CHANNEL_ID: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
            ShipBob SMA channel id on Faire's parent merchant account, used as shipbob_channel_id for parent-account
            POST /order. Prod SMA is 347441; staging and prerelease SMA is 117147. Read when createOrder uses
            ParentAccount, which is gated by FULFILLMENT_BATCHING_USE_PARENT_ACCOUNT_BRANDS_260702.
            Recheck after 2031-09-08 that the channel is still live and the ids are still correct.
        """.trimIndent(),
        defaultValue = 347441L,
    )

    val ENABLE_FBF_BUNDLE_INVENTORY_SYNC_260622: FeatureToggleSetting<Boolean, Token<TokenType.BRAND>> by featureToggle(
        identifierType = SettingIdentifierType.BrandToken,
        docs = "Enable the dedicated bundle-inventory compute job, which derives each bundle's availability from " +
            "its components and writes it to Faire. Should be enabled alongside " +
            "ENABLE_FBF_SKIP_BUNDLE_INVENTORY_SYNC so the main sync does not fight the computed value.",
        notifyAfter = "2026-12-22",
        defaultValue = false,
        defaultTestValue = true,
    )

    val SHIPBOB_DEFAULT_INBOUND_FULFILLMENT_CENTER_ID: ConfigurationSetting<String, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "External ShipBob fulfillment center id that brand-created inbound shipments (WROs) are sent to. " +
            "Must match external_fulfillment_center_id of an ACTIVE row in fulfillment_centers in the same " +
            "environment. ShipBob sandbox ids differ from production ids, so staging and prerelease need their own " +
            "value. Production is 319 (US (IL) Midwest Hub 2). Does not affect polling or ingest, which use the " +
            "fulfillment center ShipBob reports on each shipment.",
        defaultValue = "319",
    )

    val ENABLE_FBF_INVENTORY_SYNC_IN_FLIGHT_FORMULA_261117: FeatureToggleSetting<Boolean, Token<TokenType.BRAND>> by featureToggle(
        identifierType = SettingIdentifierType.BrandToken,
        docs = """
            For brands with shipment tracking sync enabled, write the ShipBob fulfillable quantity minus the
            exception quantity plus the cases in flight, never below 0, times the case size, instead of the ShipBob
            on hand. Items without a ShipBob fulfillable quantity use the ShipBob on hand.
        """.trimIndent(),
        notifyAfter = "2027-05-17",
        defaultValue = false,
        defaultTestValue = true,
    )

    val ENABLE_SHIPPING_PRODUCT_REPLICATION_261202: FeatureToggleSetting<Boolean, Token<TokenType.BRAND>> by
        featureToggle(
            identifierType = SettingIdentifierType.BrandToken,
            docs = "Kill switch gating the shipping CRDB product replica consumers (products, product_options, " +
                "product_option_fulfillment_preferences) per brand. When off for a brand, all three consumers " +
                "drop events for that brand without DB writes.",
            notifyAfter = "2027-06-02",
            defaultValue = false,
            defaultTestValue = true,
        )
}
