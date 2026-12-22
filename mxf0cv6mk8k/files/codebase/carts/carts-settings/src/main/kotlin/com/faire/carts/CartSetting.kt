package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.proto.ProductArea
import com.faire.core.logging.proto.ProductArea.CART
import com.faire.core.logging.proto.ProductArea.FAIRE_SOURCE
import com.faire.core.logging.proto.ProductArea.NAVIGATION_INFRASTRUCTURE
import com.faire.core.logging.proto.ProductArea.ORDER_SUBMISSION
import com.faire.core.logging.proto.ProductArea.PREPACKS
import com.faire.core.logging.proto.ProductArea.PRODUCT_PURCHASABILITY
import com.faire.core.logging.proto.ProductArea.UNLISTED_PRODUCTS
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.proto.data.FilterSection.FieldName
import com.faire.proto.settings.DailyRefreshBrandCartDetailsConfig
import com.faire.proto.settings.ThreeVariantXP
import com.faire.settings.DiscoveryAppHoldoutSetting.DISCOVERY_APP_HOLDOUT_260915
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.ExperimentSetting
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.RetailerOrBrandOrSessionToken
import com.faire.settings.definitions.SettingHashOverride
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.SettingIdentifierType.BrandToken
import com.faire.settings.definitions.SettingIdentifierType.NoIdentifier
import com.faire.settings.definitions.SettingIdentifierType.RetailerToken
import com.faire.settings.definitions.SettingIdentifierType.RetailerTokenInSession
import com.faire.settings.definitions.SettingIdentifierType.RetailerTokenOrBrandTokenOrLoggedOutSessionToken
import com.faire.settings.definitions.SettingIdentifierType.SessionToken
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.BRAND_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.LOGGED_IN_RETAILER_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_ANDROID
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_IOS
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_MIDDLEWARE
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.SESSION_RECORDING_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.VISITOR_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition
import com.faire.settings.types.DurationValue

object CartSetting : ObjectSettingsCollectionDefinition(CART) {

    internal val DEFAULT_CART_FILTER_SECTION_DISPLAY_ORDER = listOf(
        FieldName.INSIDER,
        FieldName.CART_MINIMUM_REACHED,
        FieldName.CART_ON_SALE,
        FieldName.CART_SUBMITTED_FOR_REVIEW,
        FieldName.CART_SAVED_FOR_LATER,
        FieldName.USER,
    ).map { it.name }

    internal fun dailyRefreshBrandCartDetailsConfig(
        enabled: Boolean = false,
        jobBatchSize: Int = 100,
        cartAgeThresholdMaxDays: Long? = null,
        cartAgeThresholdMinDays: Long? = null,
    ): DailyRefreshBrandCartDetailsConfig {
        return DailyRefreshBrandCartDetailsConfig(
            enabled = enabled,
            jobBatchSize = jobBatchSize,
            cartAgeThresholdMaxDays = cartAgeThresholdMaxDays,
            cartAgeThresholdMinDays = cartAgeThresholdMinDays,
        )
    }

    val IOS_LAZY_CART_SUMMARY_250801: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = "Don't load cart summary when not in cart on iOS",
        defaultValue = false,
        defaultTestValue = true,
        recordAccessInActionMetadata = true,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_IOS),
        notifyAfter = "2025-10-01",
    )

    val HIGH_RETURNER_CART_VOLUME_OVERFLOW_CENTS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = """
            Retailer see cart toast when the cart volume is >= order minimum + HIGH_RETURNER_CART_VOLUME_OVERFLOW_CENTS
        """.trimIndent(),
        defaultValue = 100_00L,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, VISITOR_WEB),
    )

    val MAX_CART_ITEM_ISSUE_EVENT_RETRIES: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "How many times to retry processing the same cart item issue event",
        defaultValue = 3,
    )

    val ENABLE_CART_ITEM_ISSUE_PRICE_SHADOW_LOOKUP: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "Enable the extra read to measure unchanged effective prices for cart item issue candidates.",
        defaultValue = false,
    )

    val MULTI_BRAND_ACTIONS_MAX_MOVE_DELETE_BRAND_COUNT: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "The maximum number of selected brands that can move or delete together",
        defaultValue = 500,
        exposeToPages = exposeToPages(
            PUBLIC,
            RETAILER_WEB,
            LOGGED_IN_RETAILER_WEB,
            RETAILER_MIDDLEWARE,
            RETAILER_IOS,
            RETAILER_ANDROID,
        ),
    )

    val LOG_CART_ITEM_ISSUE_CREATION_DELETION: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "Enable logging of cartItem issue creation and deletion to debug already created constraint exceptions",
        defaultValue = false,
        defaultTestValue = true,
    )

    val LOG_PREPACK_PRICE_LOOKUP: ConfigurationSetting<Boolean, Token<RETAILER>> by configuration(
        identifierType = RetailerToken,
        docs = "Enable detailed logging of prepack price lookup in cart",
        defaultValue = false,
        defaultTestValue = true,
    )

    val UNLISTED_PRODUCTS_REQUESTS_MAX_REQUESTED_PRICE_CENTS: ConfigurationSetting<Long, RetailerOrBrandOrSessionToken>
        by configuration(
            identifierType = RetailerTokenOrBrandTokenOrLoggedOutSessionToken,
            defaultValue = 1000_00L,
            docs = """
                The maximum price in cents that a retailer can request or a brand can accept an unlisted product
                for legal compliance (FD-261746)
            """.trimIndent(),
            exposeToPages = exposeToPages(PUBLIC, BRAND_WEB, RETAILER_WEB, VISITOR_WEB),
            productArea = UNLISTED_PRODUCTS,
        )

    val CART_ITEM_ISSUE_RECALCULATION_CART_AGE_THRESHOLD: ConfigurationSetting<DurationValue, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "Controls how old of carts we recalculate cart item issues for.",
        defaultValue = DurationValue.ofDays(180),
    )

    val PRODUCT_VARIATION_MAP_EVENT_CONSUMER_BATCH_SIZE: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        defaultValue = 100,
        docs = "Batch size to process product variation map events",
    )

    val CART_ITEM_ISSUE_AUTO_RESOLUTION_CUTOFF_MONTHS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "Number of months used as the cutoff when deleting old cart item issue resolutions",
        defaultValue = 6,
    )

    val ENABLE_SAVE_FOR_LATER_CART_REDESIGN_251203: FeatureToggleSetting<Boolean, RetailerSessionData> by featureToggle(
        identifierType = RetailerTokenInSession,
        docs = """
            Feature toggle for save-for-later functionality in cart redesign.
            Enables retailers to save brand carts for later purchase within their shopping cart.
            Related to cart redesign initiative: https://www.notion.so/faire/Cart-Redesign-24e2efb5c25a80d19f53db5e66279fbe
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-03-01",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_MIDDLEWARE, RETAILER_IOS, RETAILER_ANDROID),
        recordAccessInActionMetadata = true,
    )

    val ENABLE_CART_MULTI_SELECT_IMPROVEMENTS_260108: ExperimentSetting<Boolean, SessionData> by experiment(
        identifierType = SettingIdentifierType.RetailerTokenOrLoggedOutSessionToken,
        docs = """
            Enable showing checkboxes by default on the redesigned cart page.
            Figma: https://www.figma.com/design/iIJEkVUzuW4pwbdMH4AydG/Cart--Multi-select
            PRD: https://www.notion.so/faire/PRD-Multi-Brand-Ordering-2cc2efb5c25a80a08381e413b57d7a88
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-06-18",
        recordAccessInActionMetadata = true,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_MIDDLEWARE, RETAILER_ANDROID, RETAILER_IOS),
        hashOverride = SettingHashOverride.DifferentAcrossSameSetting("ios-retailer-relaunch"),
    )

    val ENABLE_RETAILER_CART_ENGAGEMENT_SIGNALS_261002: FeatureToggleSetting<Boolean, Token<RETAILER>> by featureToggle(
        identifierType = RetailerToken,
        docs = "Per-retailer rollout of the retailer engagement signal cart reminder Braze events. " +
            "SendRetailerEngagementSignalBrazeEventsTask only sends for retailers it is on for.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-04-02",
        productArea = ProductArea.RETAILER_MARKETING,
    )

    val ENABLE_CART_ITEM_PRICE_DROP_BRAZE_EVENT_261209: FeatureToggleSetting<Boolean, Token<RETAILER>> by featureToggle(
        identifierType = RetailerToken,
        docs = "Per-retailer rollout of the CART_ITEM_PRICE_DROP Braze event, sent for wholesale price drops on items " +
            "in the retailer's open cart. CartMarkdownSignalService only sends for retailers it is on for.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-06-09",
        productArea = ProductArea.RETAILER_MARKETING,
    )

    val ENABLE_CART_DATA_FETCHER_PRODUCER_GRAPH_260102: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = NoIdentifier,
        docs = """Replaced manual producer invocation with a producer graph.""",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-02-09",
    )

    val DISCOVERY_NET_90_TERMS_SIDE_CART_UPSELL_XP_260108: ExperimentSetting<Boolean, Token<RETAILER>> by experiment(
        identifierType = RetailerToken,
        docs = """
            Controls whether we show a (brand) side cart upsell to a retailer if they would qualify for Discovery Net 90 terms
            on the cart contents. Intended to be used by frontend to handle assignments. 
            
            Backend will use SHOULD_COMPUTE_DISCOVERY_NET_90_SIDE_CART_UPSELL_260108 to control whether the disclaimer is
            even computed.

            Feature channel: #f-net-90-improvements
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-05-03",
        productArea = ProductArea.NET_TERMS,
        exposeToPages = exposeToPages(PUBLIC, LOGGED_IN_RETAILER_WEB),
    )

    val PRODUCT_BACK_IN_STOCK_NOTIFICATION_ELIGIBILITY_DAYS_CUTOFF: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = """
            Only cart items that became purchasable within this many days from the current time
            will be considered for back-in-stock notifications
        """.trimIndent(),
        defaultValue = 30,
        defaultTestValue = 30,
        productArea = PRODUCT_PURCHASABILITY,
    )

    val PRODUCT_BACK_IN_STOCK_NOTIFICATION_ITEM_ADDED_TO_CART_DAYS_CUTOFF: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = """
            Only cart items that were added to the cart within this many days from the current time
            will be considered for back-in-stock notifications
        """.trimIndent(),
        defaultValue = 180,
        defaultTestValue = 180,
        productArea = PRODUCT_PURCHASABILITY,
    )

    val PRODUCT_BACK_IN_STOCK_NOTIFICATION_MIN_STOCK_OUT_MINUTES: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = """
            Shortest stock-out, in minutes, that a cart item's option must have had before its restock for the item
            to be a back-in-stock alert candidate; a stock-out of exactly this length qualifies. Purchasability
            tracking is updated on every stock-out, including ones that last seconds, and an alert on those would
            announce as back in stock an item the retailer most likely never saw unavailable.
        """.trimIndent(),
        defaultValue = 60,
        productArea = PRODUCT_PURCHASABILITY,
    )

    val PRODUCT_BACK_IN_STOCK_NOTIFICATION_MAX_CANDIDATE_ITEMS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = """
            Maximum number of candidate cart items one back-in-stock alert lookup reads, newest restock first. It bounds
            the candidate query, and an item past it is not considered. At 0 or below, the lookup features nothing.
        """.trimIndent(),
        defaultValue = 50,
        productArea = PRODUCT_PURCHASABILITY,
    )

    val PRODUCT_BACK_IN_STOCK_NOTIFICATION_MAX_CANDIDATE_BRAND_CARTS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = """
            Maximum number of brand carts one back-in-stock alert lookup loads and compares, keeping those whose newest
            candidate restocked most recently. It bounds the single cart data load, and a brand cart outside it is never
            featured, even when it is further above its minimum. At 0 or below, the lookup features nothing.
        """.trimIndent(),
        defaultValue = 20,
        productArea = PRODUCT_PURCHASABILITY,
    )

    val PRODUCT_BACK_IN_STOCK_NOTIFICATION_RESTOCK_AGE_PENALTY_USD_CENTS_PER_DAY: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = """
            Penalty, in USD cents, that a back-in-stock alert lookup adds to a brand cart's amount below its minimum for
            each day since its newest candidate restocked, so that an older restock needs a bigger margin above the
            minimum to be featured; 0 turns it off. It is converted once per request into the currency of the brand
            stats it is compared with, the way the brand order maximum is, so that it weighs the same in every currency.
        """.trimIndent(),
        defaultValue = 20_00L,
        productArea = PRODUCT_PURCHASABILITY,
    )

    val ENABLE_CART_FILTER_IMPROVEMENTS_260202: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = "Controls the visibility of new filters on the cart page.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-06-04",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_MIDDLEWARE, RETAILER_IOS, RETAILER_ANDROID),
        recordAccessInActionMetadata = true,
    )

    val ENABLE_CART_PROMO_IMPROVEMENTS_260506: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = "Controls promo copy and discount totals in cart previews and cart details.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-08-06",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_MIDDLEWARE, RETAILER_IOS, RETAILER_ANDROID),
        recordAccessInActionMetadata = true,
    )

    val SERVE_CART_SUMMARY_FROM_CARTS_260902: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = "Routes the cart summary request to the carts service endpoint instead of the monolith.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-12-31",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_MIDDLEWARE, RETAILER_IOS, RETAILER_ANDROID),
        recordAccessInActionMetadata = true,
    )

    val SERVE_CHECKOUT_SUMMARY_FROM_CARTS_261116: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = "Routes the checkout summary request to the carts service endpoint instead of the monolith.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-31",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_MIDDLEWARE, RETAILER_IOS, RETAILER_ANDROID),
        recordAccessInActionMetadata = true,
    )

    val RECOMPUTE_BRAND_CART_DETAILS_JOB_DEBOUNCE_SECONDS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "Determines how many seconds between which to debounce RecomputeBrandCartDetailsJobs for the same brand cart token.",
        defaultValue = 5L,
    )

    val SYSTEM_RECOMPUTE_BRAND_CART_DETAILS_JOB_DEBOUNCE_SECONDS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "Determines how many seconds between which to debounce system RecomputeBrandCartDetailsJobs for the same brand cart token.",
        defaultValue = 60L,
    )

    val MAX_ENTITIES_FOR_BRAND_CART_DETAILS_RECOMPUTE_JOB: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "Determines how many tokens to include in a RecomputeBrandCartDetailsJob.",
        defaultValue = 100,
    )

    val MAX_BRAND_CART_DETAILS_RECOMPUTE_JOBS_PER_BATCH: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "Determines how many RecomputeBrandCartDetailsJobs to publish in a single batch.",
        defaultValue = 10,
    )

    val ENABLE_BRAND_CART_DETAILS_DARK_READ_COMPARISON_260211: FeatureToggleSetting<Boolean, String> by featureToggle(
        identifierType = SettingIdentifierType.OperationIdentifier,
        docs = """
            Gates dark read comparison of computed vs persisted BrandCartDetails during cart preview
            fetches. Use setting values to control sample rate.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-05-01",
    )

    val INCLUDE_PENDING_MARKET_PROMOS_IN_DARK_READS_261020: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = NoIdentifier,
        docs = """
            When enabled, perf dark-read cart requests also load PENDING brand promo collections for the event set in
            DARK_READ_BRAND_PRODUCT_SEARCH_EVENT_TYPE_OVERRIDE, so pre-market gamedays exercise showtime promo load.
            Only applies when BRAND_PROMO_DARK_READ_ENABLED is also on and the override is set. Never affects
            non-dark-read requests, and the pending promos are never returned in responses.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-20",
    )

    val ENABLE_BRAND_CART_DETAILS_RECOMPUTE_JOB_PUBLISHING_260203: FeatureToggleSetting<Boolean, String> by featureToggle(
        identifierType = SettingIdentifierType.OperationIdentifier,
        docs = "Gates whether we publish RecomputeBrandCartDetailsJobs (and the associated upstream/downstream jobs).",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-03-01",
    )

    val COMPUTE_BRAND_CART_DETAILS_JOB_BATCH_SIZE: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "Batch size for ComputeBrandCartDetailsJob. Controls how many brand tokens are included in each job.",
        defaultValue = 100,
    )

    val DAILY_REFRESH_BRAND_CART_DETAILS_CART_AGE_THRESHOLD_DAYS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = """
            Controls how old of brand carts we skip during the daily refresh. Brand carts not updated within this duration will be skipped.
        """.trimIndent(),
        defaultValue = 180L,
    )

    val DAILY_REFRESH_BRAND_CART_DETAILS_TASK_ENABLED_260205: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = NoIdentifier,
        docs = "Gates whether the DailyRefreshBrandCartDetailsTask runs. When disabled, the task exits early without processing.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-03-01",
    )

    val DAILY_REFRESH_BRAND_CART_DETAILS_CONFIG: ConfigurationSetting<DailyRefreshBrandCartDetailsConfig, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "Configuration for DailyRefreshBrandCartDetailsTask: enabled flag, job batch size, and cart age thresholds.",
        defaultValue = dailyRefreshBrandCartDetailsConfig(),
        defaultTestValue = dailyRefreshBrandCartDetailsConfig(
            enabled = true,
            cartAgeThresholdMinDays = 1,
            cartAgeThresholdMaxDays = 180,
        ),
    )

    val ENABLE_CART_CTA_PATHS_260202: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = "Feature toggle to enable new cart CTA paths in the cart page.",
        defaultValue = false,
        defaultTestValue = true,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID),
        notifyAfter = "2026-04-01",
    )

    val USE_GET_SUMMARY_ENDPOINT_190226: FeatureToggleSetting<Boolean, RetailerSessionData> by featureToggle(
        identifierType = RetailerTokenInSession,
        docs = "Feature toggle to control usage of the GET summary endpoint on mobile clients",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-08-20",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_ANDROID, RETAILER_IOS),
    )

    val ANDROID_BRAND_CART_REPOSITORY_CACHE_260213: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = "Experiment for enabling brand cart repository cache on Android",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-08-13",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_ANDROID),
        recordAccessInActionMetadata = true,
    )

    val LIVE_OOS_VALIDATION_NON_PREPACK_260324: ExperimentSetting<Boolean, Token<RETAILER>> by experiment(
        identifierType = RetailerToken,
        docs = "Gates live OOS detection and filtering for non-prepack cart items at read time",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-09-24",
        recordAccessInActionMetadata = true,
    )

    val ENABLE_PREPACK_PACK_LEVEL_STOCK_ISSUE_261014: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = BrandToken,
        docs = """
            |When enabled for a brand, a prepack in a cart that its sizes' stock can't fill gets one pack-level
            |INSUFFICIENT_STOCK issue on every item in the pack, suggesting how many whole packs can be filled,
            |instead of a separate per-size issue suggesting that size's available units.
            |
            |Linear: https://linear.app/faire/issue/BRAND-357
        """.trimMargin(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-14",
        productArea = PREPACKS,
    )

    val LIVE_OOS_CART_ITEMS_PREPACK_261117: FeatureToggleSetting<Boolean, Token<RETAILER>> by featureToggle(
        identifierType = RetailerToken,
        docs = """
            |When enabled, out-of-stock prepacks are flagged live in the cart instead of being removed: cart item
            |issue auto-resolution skips PRODUCT_OUT_OF_STOCK for prepacks, so a restocked pack returns to the cart.
            |To support this, the prepack out-of-stock check reads pack members from product_prepacks_flattened,
            |falling back to the normalized product_collections tables for packs without a flattened row. When
            |disabled, the check joins the normalized tables and auto-resolution removes out-of-stock prepacks as
            |before.
            |
            |Keyed by retailer so the read and the auto-resolution change roll out gradually and together, and roll
            |back without a deploy.
        """.trimMargin(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-10",
        productArea = PREPACKS,
    )

    val CART_FILTER_SECTION_DISPLAY_ORDER: ConfigurationSetting<List<String>, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = """
            Ordered list of FilterSection.FieldName values controlling cart filter display order.
            Filters not in the list appear at the end.
        """.trimIndent(),
        defaultValue = DEFAULT_CART_FILTER_SECTION_DISPLAY_ORDER,
    )

    val STOCK_LABEL_IN_CART_XP_260420: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = """
            Controls whether "Only X left" / "Only X cases left" low stock labels
            are shown on cart items in the cart detail page.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-10-01",
        productArea = CART,
        exposeToPages = exposeToPages(PUBLIC),
    )

    val FAIRE_SOURCE_CART_CTA_XP_260429: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = """
            A/B experiment: "Shop brands" (control) vs "Shop Faire Source" (treatment) on the
            combined Faire Source cart CTA. JIRA: FD-340988
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-08-29",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID),
        recordAccessInActionMetadata = true,
    )

    val ENABLE_REC_MODELS_CARTS_260422: ExperimentSetting<ThreeVariantXP.Bucket, Token<RETAILER>> by experiment(
        identifierType = RetailerToken,
        docs = """
            Experiment gating new recommendation models on the cart surface.
            CONTROL: Existing carts behaviour,
            T1 (VARIANT_2): Recs displayed for up to 20 brand carts + Current models,
            T2 (VARIANT_3): Recs displayed for up to 20 brand carts + Ideas for you (updated) / Recently Viewed.
            Notion: https://www.notion.so/faire/Landing-page-rec-model-additions-proposal-3362efb5c25a80cb80a2d0152348cd8a?source=copy_link
        """.trimIndent(),
        defaultValue = ThreeVariantXP.Bucket.CONTROL,
        defaultTestValue = ThreeVariantXP.Bucket.VARIANT_2,
        notifyAfter = "2026-06-22",
        recordAccessInActionMetadata = true,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB),
    )

    val ENABLE_REC_MODELS_CARTS_260622: ExperimentSetting<ThreeVariantXP.Bucket, Token<RETAILER>> by experiment(
        identifierType = RetailerToken,
        docs = """
            Experiment gating new recommendation models on the cart surface.
            CONTROL: Existing carts behaviour,
            TREATMENT (VARIANT_2): Recs displayed for up to 20 brand carts + Current models.
            Notion: https://www.notion.so/faire/Landing-page-rec-model-additions-proposal-3362efb5c25a80cb80a2d0152348cd8a?source=copy_link
        """.trimIndent(),
        defaultValue = ThreeVariantXP.Bucket.CONTROL,
        defaultTestValue = ThreeVariantXP.Bucket.VARIANT_2,
        notifyAfter = "2026-09-22",
        recordAccessInActionMetadata = true,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB),
        deprecatedMessage = "Experiment concluded and rolled back to control (neutral-to-negative performance). " +
            "The cart surface always renders the control (existing carts) recommendations experience. " +
            "Delete this setting once no client reads it.",
    )

    val MOBILE_CART_ORGANIZATION_260508: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = "Enable mobile cart organization XP",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-08-31",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_IOS, RETAILER_ANDROID),
    )

    val MOBILE_IMPROVE_TOTALS_VISIBILITY_260609: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = "Improve totals visibility in mobile cart surfaces",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-09-09",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_IOS, RETAILER_ANDROID),
    )

    val MOBILE_FS_CART_BRAND_LEVEL_INTERACTIONS_260722: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = """
            A/B experiment for brand-level interactions on native mobile Faire Source cart and brand cart screens.
            Treatment also shortens shipment group title and estimated delivery text for single-row mobile headers.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-22",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_IOS, RETAILER_ANDROID),
    )

    val MOBILE_CHECKOUT_CTA_ON_TOAST_260724: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = """
            Show a checkout button (instead of view cart) on the native mobile add-to-cart
            toast on the Brand page and PDP when the brand cart is over minimum.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-24",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_IOS, RETAILER_ANDROID),
    )

    val MOBILE_CART_TITLE_TOP_APP_BAR_260714: FeatureToggleSetting<Boolean, RetailerSessionData> by featureToggle(
        identifierType = RetailerTokenInSession,
        docs = "Show cart title in the top app bar on native mobile cart surfaces",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-14",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_IOS, RETAILER_ANDROID),
    )

    val MOBILE_CART_FOOTER_REDESIGN_260821: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = "Enable cart footer redesign on mobile",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-21",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_IOS, RETAILER_ANDROID),
    )

    val MOBILE_CART_COMPACT_ITEMS_260824: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = "Enable the compact cart item layout on native mobile cart surfaces",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-24",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_IOS, RETAILER_ANDROID),
        hashOverride = SettingHashOverride.DifferentAcrossSameSetting("compact_cart_mobile_26_36"),
    )

    val ENABLE_FIX_CART_ISSUES_ENDPOINT_260514: FeatureToggleSetting<Boolean, Token<RETAILER>> by featureToggle(
        identifierType = RetailerToken,
        docs = """
            Deprecated — use ENABLE_FIX_CART_ISSUES_ENDPOINT_260601 instead.
            XP for the /api/v2/carts/{cartToken}/fix-issues endpoint that clients can use to
            auto-heal failing order submissions by adjusting cart item quantities.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-11-14",
        productArea = ORDER_SUBMISSION,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID),
        recordAccessInActionMetadata = true,
        deprecatedMessage = "Replaced by ENABLE_FIX_CART_ISSUES_ENDPOINT_260601",
    )

    val ENABLE_FIX_CART_ISSUES_ENDPOINT_260601: ExperimentSetting<Boolean, Token<RETAILER>> by experiment(
        identifierType = RetailerToken,
        docs = """
            Deprecated — the /api/v2/carts/{cartToken}/fix-issues endpoint has been removed.
            Retained until client references are cleaned up; removal tracked in a follow-up PR.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-11-14",
        productArea = ORDER_SUBMISSION,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID),
        recordAccessInActionMetadata = true,
        deprecatedMessage = "fix-issues endpoint removed; retained for client cleanup, remove in follow-up",
    )

    val ENABLE_BRAND_CART_FBF_STATUS_SYNC_260603: FeatureToggleSetting<Boolean, String> by featureToggle(
        identifierType = SettingIdentifierType.OperationIdentifier,
        docs = "Gates syncing of brand carts when FBF enrollment status changes",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-09-03",
    )

    val ENABLE_CART_UPDATE_COALESCING_LOCK_260603: FeatureToggleSetting<Boolean, Token<RETAILER>> by featureToggle(
        identifierType = RetailerToken,
        docs = "Runtime kill-switch for per-cart coalescing lock during cart updates.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-09-03",
        recordAccessInActionMetadata = true,
    )

    val CART_UPDATE_COALESCING_LOCK_GIVE_UP_TIME: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "How long a cart update request waits to acquire the coalescing lock before giving up, in milliseconds.",
        defaultValue = 500L,
    )

    val CART_UPDATE_LOCK_DURATION_MS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "Redis lock TTL for per-cart coalescing lock during cart updates, in milliseconds.",
        defaultValue = 3000L,
    )

    val SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123: ExperimentSetting<Boolean, Token<RETAILER>> by experiment(
        identifierType = RetailerToken,
        docs = """
            When true, the cart refetch after a cart update skips synchronous cart item issue auto-resolution and leaves
            it to the async AutoResolutionJob. That auto-resolution opens a second write transaction outside the
            per-cart coalescing lock. Order placement still blocks carts with stale items.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-23",
        recordAccessInActionMetadata = true,
    )

    val ENABLE_CART_UPDATE_PRODUCER_GRAPH_XP_261124: ExperimentSetting<Boolean, Token<RETAILER>> by experiment(
        identifierType = RetailerToken,
        docs = """
            When true, a retailer cart update runs as producer graphs: catalog reads and request checks run in parallel
            before the per-cart coalescing lock, cart item issues are recalculated by a ForceRefreshCartJob published
            after the write commits instead of inside the write transaction, and the response is built without
            synchronous auto-resolution. Only read for retailers in the treatment of
            SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123, so the two paths differ only in how the update runs.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-24",
        recordAccessInActionMetadata = true,
    )

    val ENABLE_CART_UPDATE_RESPONSE_SHADOW_COMPARISON_261124: FeatureToggleSetting<Boolean, String> by featureToggle(
        identifierType = SettingIdentifierType.OperationIdentifier,
        docs = """
            Samples retailer cart updates that run outside ENABLE_CART_UPDATE_PRODUCER_GRAPH_XP_261124 and builds their
            response a second time with the producer graph response, then records whether the two match. Only applies
            when SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123 is on for the retailer, so neither response
            writes. Use the rollout percentage as the sample rate.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-24",
    )

    val PUBLISH_CART_ITEM_ISSUE_REFRESH_AFTER_CART_UPDATE_261203: FeatureToggleSetting<Boolean, String> by featureToggle(
        identifierType = SettingIdentifierType.OperationIdentifier,
        docs = """
            Samples retailer cart updates that still recalculate cart item issues inside the write transaction, and also
            publishes a ForceRefreshCartJob for the changed cart items after the commit. Used to check the job's lag and
            errors before ENABLE_CART_UPDATE_PRODUCER_GRAPH_XP_261124 moves the recalculation out of the transaction.
            Use the rollout percentage as the sample rate.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-03",
    )

    val SKIP_AUTO_RESOLUTION_ON_CART_FETCHES_XP_261211: ExperimentSetting<Boolean, Token<RETAILER>> by experiment(
        identifierType = RetailerToken,
        docs = """
            When true, cart reads skip synchronous cart item issue auto-resolution and leave it to the async
            AutoResolutionJob: the cart and brand cart fetches (including the checkout page's), the cart list summary,
            the Faire Source cart and the ready-to-checkout check. The refetch after a cart update is gated by
            SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123 instead. Order placement still blocks carts with
            stale items.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-11",
        recordAccessInActionMetadata = true,
    )

    val ENABLE_MULTI_BRAND_CART_NEW_RETAILERS_260603: ExperimentSetting<Boolean, Token<RETAILER>> by experiment(
        identifierType = RetailerToken,
        docs = """
            Gates the multi-brand cart experience for new retailers.
            Enables persistent checkout footer, desktop side-panel multi-select, and
            mobile cart navigation improvements for new retailer cohorts.
            PRD: https://www.notion.so/faire/Multi-Brand-Cart-for-New-Retailers-36c2efb5c25a806e928dd38fbb0deb15
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-12-03",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_MIDDLEWARE, SESSION_RECORDING_WEB),
        recordAccessInActionMetadata = true,
    )

    val ENABLE_ATC_CONFETTI_XP_260814: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = "A/B experiment on Faire Source ATC toast confetti and confetti fatigue rules",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-14",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID),
        hashOverride = SettingHashOverride.DifferentAcrossSameSetting("relaunch_261208"),
    )

    val FAIRE_SOURCE_CART_COLLABORATORS_260818: FeatureToggleSetting<Boolean, RetailerSessionData> by featureToggle(
        identifierType = RetailerTokenInSession,
        docs = """
            Gates showing collaborator info on the Faire Source cart for retailers.
            Exposed to web and mobile clients.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-18",
        productArea = FAIRE_SOURCE,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID),
    )

    val ENABLE_VARIATION_BASED_OPTION_STYLES_260820: FeatureToggleSetting<Boolean, SessionData> by featureToggle(
        identifierType = SessionToken,
        docs = """
            Gates deriving a product option's style from its replicated variations: display fields are composed
            at read time from `product_option_variations` plus the shared localization store, and open-sizing
            grouping keys on a locale-invariant style key built from the same rows.

            One switch covers both halves because they are the same migration and a group key is only
            meaningful against keys built the same way. Composing display text before grouping moves off it
            would leave minimum-order-quantity semantics depending on the localization store.

            Keyed on the session because every cart read and update resolves it, and a per-product lookup on
            that path is too slow. The session is 1:1 with the request, so a single comparison always sees one
            value. Off resolves the pre-composed rows exactly as before this setting existed, which makes this
            the kill switch for the migration.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-20",
        productArea = CART,
    )

    val ENABLE_COMPOSED_OPTION_STYLE_CACHE_WARMING_260821: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = NoIdentifier,
        docs = """
            Warms the composed option style cache in the background whenever the pre-composed cache misses, so
            that a session opted in to `ENABLE_VARIATION_BASED_OPTION_STYLES_260820` reads a warm cache rather
            than paying for composition on its first cart load.

            Warming follows real traffic, so coverage matches the product options and locales actually being
            served rather than the whole catalog. Both caches share a one-day TTL, so their misses roughly
            coincide and warming on a pre-composed miss keeps the composed entry warm while traffic flows.

            Global rather than bucketed because warming never changes what a session is served: it only
            decides whether an entry is already present when a session asks for it. Turning it off leaves
            opted-in sessions composing on demand.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-21",
        productArea = CART,
    )

    val MOBILE_PREDICTIVE_CART_FEEDBACK_260820: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = """
            Gates the optimistic/predictive add-to-cart feedback (loading → checkmark → CTA on the
            Brand page quick-add stepper, iOS only).
            See XP doc: https://app.notion.com/p/3c22efb5c25a81f59c53ec725a332c09 and Linear project
            https://linear.app/faire/project/cart-editing-visual-improvements-38643d831089/overview (APP-154).
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-20",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_IOS),
        subjectToHoldouts = setOf(DISCOVERY_APP_HOLDOUT_260915),
    )

    val MOBILE_MULTI_BRAND_CART_TOAST_261006: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = """
            Shows the native mobile add to cart toast, with a "View cart" CTA, on multi 
            brand surfaces (Search, Category nav, Home, Reorder Hub).
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-04-06",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_IOS, RETAILER_ANDROID),
        subjectToHoldouts = setOf(DISCOVERY_APP_HOLDOUT_260915),
        hashOverride = SettingHashOverride.DifferentAcrossSameSetting("relaunch_261214"),
    )

    val MOBILE_CART_BADGE_OPTIMISTIC_UPDATES_261001: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = """
            Updates the cart tab badge optimistically on add to cart, before the server responds (iOS only).
            See XP doc: https://app.notion.com/p/3f92efb5c25a81b8b50cfe65ee8dfd26 and Linear issue
            https://linear.app/faire/issue/APP-172.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-04-14",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_IOS),
        subjectToHoldouts = setOf(DISCOVERY_APP_HOLDOUT_260915),
    )

    val MOBILE_BRAND_CART_HIDE_TAB_BAR_261207: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = """
            Hides the bottom tab bar on the brand cart screen and the screens pushed above it, so that
            cart to checkout is a focused flow without tab navigation. Assigned when the retailer opens a
            brand cart in the native retailer apps.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-04-30",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_IOS, RETAILER_ANDROID),
        productArea = NAVIGATION_INFRASTRUCTURE,
        subjectToHoldouts = setOf(DISCOVERY_APP_HOLDOUT_260915),
    )

    val ENABLE_CARTS_SHIP_TO_ADDRESS_RESOLVER_260828: FeatureToggleSetting<Boolean, Token<RETAILER>> by featureToggle(
        identifierType = RetailerToken,
        docs = """
            When enabled, CartsFreeShippingServiceDataLoader resolves the free-shipping ship-to address
            via CartsShipToAddressResolver.getDefaultShipToAddress (store default -> last order ->
            storefront -> owner default -> country), matching the monolith's
            RealShipToAddressResolver.getDefaultShipToAddress precedence. When disabled, it keeps the
            legacy retailer.defaultShippingAddress -> retailer.address -> country chain, which disagrees
            with the monolith and can pick a different free-shipping zone for the same retailer.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-09",
        productArea = ProductArea.SHIPPING,
    )

    val FAIRE_SOURCE_BRAND_CART_SELECTION_XP_260914: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = """
            A/B experiment enabling brand cart selection on the Faire Source cart, where retailers choose which
            brand carts are included in the Faire Source order before checking out. Control keeps every eligible
            brand cart included.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-14",
        productArea = FAIRE_SOURCE,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID),
        recordAccessInActionMetadata = true,
    )

    val FS_CART_MULTI_USER_SUPPORT_261028: ExperimentSetting<Boolean, Token<RETAILER>> by experiment(
        identifierType = RetailerToken,
        docs = "Enable Faire Source multiuser cart submission",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-04-28",
        productArea = FAIRE_SOURCE,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID),
        recordAccessInActionMetadata = true,
    )

    val FS_CART_MULTI_USER_SUPPORT_261201: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = "Enable Faire Source multiuser cart submission",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-04-28",
        productArea = FAIRE_SOURCE,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID),
        recordAccessInActionMetadata = true,
    )

    val GLOBAL_SIDE_CART_260925: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = """
            A/B experiment enabling the global side cart for logged-in retailers on web.
            Design doc: https://app.notion.com/p/faire/Global-Side-Cart-3df2efb5c25a801d8b48d4f12c8c1945
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-25",
        exposeToPages = exposeToPages(PUBLIC, LOGGED_IN_RETAILER_WEB),
        recordAccessInActionMetadata = true,
    )

    val ENABLE_CART_ITEM_CHECKOUT_EVENT_LOGGING_261117: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = NoIdentifier,
        docs = """
            Gates logging of the cart-cart_item_checkout_event-action_category_unknown PETE event (CartItemCheckoutEvent)
            from CartCheckoutProcessor.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-01",
        productArea = ProductArea.CART,
    )

    val ENABLE_RETAILER_COACH_CART_BANNER_261211: FeatureToggleSetting<Boolean, Token<RETAILER>> by featureToggle(
        identifierType = RetailerToken,
        docs = """
            Carts-side kill switch gating the RetailersClient.isRetailerCoachEligible RPC and
            CartRetailerCoachBanner on GET /api/v2/carts/brand-carts (web/mWeb first page only).
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-06-11",
        productArea = ProductArea.OPENING_SOON,
    )
}
