package com.faire.catalogs.inventory.settings

import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.ExperimentSetting
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.BRAND_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.SESSION_RECORDING_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object CatalogsInventorySetting : ObjectSettingsCollectionDefinition(ProductArea.INVENTORY) {
    val BRAND_INVENTORY_PREORDER_TAB_ENABLED_260408: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = SettingIdentifierType.BrandToken,
        docs = "Enables preorder-only inventory tab behavior for brands.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-15",
        recordAccessInActionMetadata = true,
        productArea = ProductArea.INVENTORY,
        exposeToPages = exposeToPages(PUBLIC, BRAND_WEB, SESSION_RECORDING_WEB),
    )

    val BRAND_INVENTORY_UNPUBLISHED_TAB_ENABLED_260820: ExperimentSetting<Boolean, Token<BRAND>> by experiment(
        identifierType = SettingIdentifierType.BrandToken,
        docs = "Enables the Unpublished inventory tab for brands. When enabled, the availability tabs " +
            "(In stock, Out of stock, Preorder) become published-only and unpublished options are counted and " +
            "listed under their own UNPUBLISHED bucket, keeping All an additive sum of the tabs.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-20",
        recordAccessInActionMetadata = true,
        productArea = ProductArea.INVENTORY,
        exposeToPages = exposeToPages(PUBLIC, BRAND_WEB, SESSION_RECORDING_WEB),
    )

    /**
     * When enabled, `GetOptionInventories` honors `optionLifecycleStates = [DRAFT, ...]` on the request and
     * actually returns options in those lifecycle states (including options whose parent product is in DRAFT
     * or SOFT_DELETED). When disabled, the endpoint preserves the historical behavior of restricting the
     * returned options (and their parent products) to PUBLISHED/UNPUBLISHED.
     */
    val BRAND_INVENTORY_RETURN_DRAFT_OPTIONS_260421: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = SettingIdentifierType.BrandToken,
        docs = "When enabled, GetOptionInventories returns options matching optionLifecycleStates outside of " +
            "PUBLISHED/UNPUBLISHED (e.g. DRAFT, SOFT_DELETED), including options under products in those states.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-10-21",
        recordAccessInActionMetadata = true,
        productArea = ProductArea.INVENTORY,
    )

    val INVENTORY_SIGNAL_FORECAST_DOS_ENABLED_260817: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Killswitch for forecast-driven low stock. On: options with a demand forecast take low stock from it " +
            "and every other option uses the trailing-sales rule. Off: no DynamoDB reads, no forecast-refresh " +
            "consumption, no inventory_daysofsupply_shadow rows, and every option uses the trailing-sales rule. " +
            "Safe to flip during an incident without a deploy.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-15",
        recordAccessInActionMetadata = false,
        productArea = ProductArea.INVENTORY,
    )

    val INVENTORY_SIGNAL_FORECAST_DOS_SHADOW_SAMPLE_RATE: ConfigurationSetting<Double, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Share of orderable, inventory-tracked, non-continue-selling options whose low-stock decision is " +
            "logged to the inventory_daysofsupply_shadow Firehose. 0.0 disables logging, 1.0 logs every such option; " +
            "values outside 0.0..1.0 saturate. Nested under INVENTORY_SIGNAL_FORECAST_DOS_ENABLED_260817.",
        defaultValue = 0.001,
    )

    val INVENTORY_SIGNAL_LOW_STOCK_DAYS_OF_SUPPLY_THRESHOLD: ConfigurationSetting<Double, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Days-of-supply threshold below which a product option is flagged as LOW_STOCK.",
        defaultValue = 14.0,
    )

    val INVENTORY_SIGNAL_FBF_LOW_STOCK_DAYS_OF_SUPPLY_THRESHOLD: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Days-of-supply threshold below which a Fulfilled by Faire brand's product option is flagged as LOW_STOCK.",
        defaultValue = 56,
    )

    val INVENTORY_SIGNAL_LOW_STOCK_MIN_UNITS_SOLD_30D: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Minimum L30D units sold required before the low-stock signal is computed; below this the option " +
            "is treated as IN_STOCK to avoid days-of-supply noise from very small denominators.",
        defaultValue = 30L,
    )

    val INVENTORY_SIGNAL_LOW_STOCK_MIN_UNITS_SOLD_90D: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Minimum L90D units sold required for the L90D slow-mover branch of the hybrid low-stock " +
            "qualification gate. Combined with the L30D gate via OR: an option qualifies for low-stock " +
            "computation if either L30D >= INVENTORY_SIGNAL_LOW_STOCK_MIN_UNITS_SOLD_30D OR " +
            "L90D >= INVENTORY_SIGNAL_LOW_STOCK_MIN_UNITS_SOLD_90D.",
        defaultValue = 15L,
    )

    val INVENTORY_SIGNAL_SELLING_FAST_MIN_UNITS_SOLD_30D: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Minimum L30D units sold required before the selling-fast signal is computed.",
        defaultValue = 30L,
    )

    val INVENTORY_SIGNAL_SELLING_FAST_VELOCITY_RATIO: ConfigurationSetting<Double, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Multiplier applied to the prior-23-day daily baseline; when L7 daily velocity exceeds this " +
            "multiple of the baseline, the option is flagged as selling fast.",
        defaultValue = 1.25,
    )

    val INVENTORY_SIGNAL_OPTION_RECOMPUTE_DELAY_SECONDS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Debounce period (in seconds) used by MaybeRecomputeOptionInventorySignalsJobHandler " +
            "as both the Redis TTL and the delayed-publish offset. Per-option publishes within this " +
            "window of a recent run are scheduled (or dropped if a future fire is already in flight). " +
            "Sets the bound on how stale an option signal can be after a signal-input change.",
        defaultValue = 10,
        defaultTestValue = 0,
    )

    val INVENTORY_SIGNAL_PRODUCT_RECOMPUTE_DELAY_SECONDS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Debounce period (in seconds) used by MaybeRecomputeProductInventorySignalsJobHandler " +
            "as both the Redis TTL and the delayed-publish offset. Per-product publishes within this " +
            "window of a recent run are scheduled (or dropped if a future fire is already in flight). " +
            "Sets the bound on how stale a product signal can be after an option-signal change.",
        defaultValue = 10,
        defaultTestValue = 0,
    )

    val INVENTORY_SIGNAL_BRAND_FAN_OUT_PAGE_SIZE: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Page size used by RecomputeBrandInventorySignalsJobHandler when paginating a brand's options for fan-out.",
        defaultValue = 50,
    )

    val INVENTORY_SIGNAL_INLINE_RECOMPUTE_BULK_THRESHOLD: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Per-call cap on touched option tokens for the inline inventory-signal recompute path; " +
            "above this size the orchestrator falls back to the async listener path.",
        defaultValue = 50,
    )

    val BULK_ON_HAND_INVENTORY_UPDATE_BACKGROUND_ROW_THRESHOLD: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Minimum number of on-hand rows in a bulk inventory update before it is saved in the background.",
        defaultValue = 1000,
    )

    val INVENTORY_ALERTS_ENABLED_261006: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = SettingIdentifierType.BrandToken,
        docs = "Kill switch and pilot allowlist for brand inventory alert pushes. When on for a brand, async " +
            "product inventory recomputes record alertable status transitions and the brand alert digest runs.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-06",
        recordAccessInActionMetadata = false,
        productArea = ProductArea.INVENTORY,
    )

    val INVENTORY_ALERT_TARGET_STATUSES: ConfigurationSetting<List<String>, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Product inventory statuses that record a brand inventory alert transition when a product's " +
            "status worsens into one of them.",
        defaultValue = listOf(ProductInventoryStatus.OUT_OF_STOCK.name),
    )

    val INVENTORY_ALERT_BRAND_PUSH_CAP_MINUTES: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Minimum minutes between two brand inventory alert digests for the same brand.",
        defaultValue = 240L,
    )

    val INVENTORY_ALERT_PUSH_XP_261006: ExperimentSetting<Boolean, Token<BRAND>> by experiment(
        identifierType = SettingIdentifierType.BrandToken,
        docs = "Brand-level experiment for brand inventory alert pushes. Treatment sends the digest push; control " +
            "records the digest without sending.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-06",
        recordAccessInActionMetadata = false,
        productArea = ProductArea.INVENTORY,
    )

    val INVENTORY_ALERT_PUSH_DELIVERY_ENABLED_261204: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
            Inventory-only push delivery kill switch. When off, inventory alert transitions, eligibility,
            and INVENTORY_ALERT_PUSH_XP_261006 assignments still run and record, while treatment push events
            are suppressed without leaving pending rows for a catch-up burst.
        """.trimIndent(),
        defaultValue = true,
        defaultTestValue = false,
        notifyAfter = "2027-03-04",
        recordAccessInActionMetadata = false,
        productArea = ProductArea.INVENTORY,
    )

    val INVENTORY_ALERT_PUSH_XP_CUTOVER_EPOCH_MILLIS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
            UTC epoch milliseconds of the INVENTORY_ALERT_PUSH_XP_261006 50/50 cutover used to flag
            prior-exposed brands that already received unconditional inventory alert pushes. Zero when unset.
        """.trimIndent(),
        defaultValue = 0L,
    )
}
