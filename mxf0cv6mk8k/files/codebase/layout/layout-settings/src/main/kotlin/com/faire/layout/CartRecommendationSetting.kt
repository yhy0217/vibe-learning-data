package com.faire.layout

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.ExperimentSetting
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingHashOverride
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_ANDROID
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_IOS
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.SESSION_RECORDING_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object CartRecommendationSetting : ObjectSettingsCollectionDefinition(ProductArea.CART_RECOMMENDATIONS) {
    val CART_PAGE_REORDER_CAROUSEL_API_ENABLED_260624: FeatureToggleSetting<Boolean, RetailerSessionData> by featureToggle(
        identifierType = SettingIdentifierType.RetailerTokenInSession,
        docs = "Killswitch for GET /api/v3/layout/cart/details. When off, the endpoint returns an empty " +
            "ViewLayout without running the reorder recommender. Roll out to 100% before ramping " +
            "CART_PAGE_REORDER_CAROUSEL_ENABLED_260407 experiment traffic.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-10-07",
        productArea = ProductArea.CART_RECOMMENDATIONS,
    )

    val CART_PAGE_REORDER_CAROUSEL_ENABLED_260407: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = SettingIdentifierType.RetailerTokenInSession,
        docs = "Enable the reorder carousel on the cart details page, showing previously ordered products per brand.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-10-07",
        recordAccessInActionMetadata = true,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID),
    )

    val CART_PAGE_REORDER_CAROUSEL_MIN_PRODUCTS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Minimum number of eligible products required to show the reorder carousel on the cart page.",
        defaultValue = 2,
    )

    val CART_PAGE_REORDER_CAROUSEL_MAX_PRODUCTS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Maximum number of candidate products to fetch from the database for the reorder carousel.",
        defaultValue = 20,
    )

    val CART_PAGE_REORDER_CAROUSEL_REORDER_LOOKBACK_DAYS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Number of days to look back when filtering out products from the carousel that have been reordered recently.",
        defaultValue = 14,
    )

    val SIDE_CART_RECOMMENDATIONS_MIN_PRODUCTS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Minimum number of resolved product tiles required to show the side cart recommendations carousel.",
        defaultValue = 1,
    )

    val SIDE_CART_RECOMMENDATIONS_MAX_PRODUCTS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Number of products to show in the side cart recommendations carousel.",
        defaultValue = 6,
    )

    val CART_RECOMMENDATIONS_RPC_CANDIDATE_COUNT: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "maxNumResults for the Complete-Your-Cart search RPC.",
        defaultValue = 50,
    )

    val FULL_CART_RECOMMENDATIONS_MIN_PRODUCTS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Minimum number of resolved product tiles required to show the Complete-Your-Cart carousel " +
            "on the cart details page.",
        defaultValue = 4,
    )

    val FULL_CART_RECOMMENDATIONS_MAX_PRODUCTS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Number of products to show in the Complete-Your-Cart carousel on the cart details page.",
        defaultValue = 20,
    )

    val MIGRATE_CART_LIST_RECOMMENDATIONS_TO_LAYOUT_SERVICE_260921:
        ExperimentSetting<Boolean, RetailerSessionData> by experiment(
            identifierType = SettingIdentifierType.RetailerTokenInSession,
            docs = "Migrate cart-list recommendations to layout service (web, iOS, Android). " +
                "Treatment: GET /api/v3/layout/cart/list. Control: web " +
                "GET /api/layout/carts/empty-cart, mobile GET /api/v2/layout/cart-page. " +
                "Delete once fully rolled out. " +
                "Relaunched under the 'logged-in-retailers relaunch' audience; the hash override " +
                "re-randomizes bucket allocation so retailers are not placed back into their original arm. " +
                "On web, the cart-list recs match control: PYML first, with no real-time ranking or " +
                "10-product cap.",
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2026-12-21",
            recordAccessInActionMetadata = true,
            exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID),
            hashOverride = SettingHashOverride.DifferentAcrossSameSetting("relaunch_261020"),
        )

    val GAP_AWARE_CART_RECOMMENDATIONS_ENABLED_260915: FeatureToggleSetting<Boolean, Token<RETAILER>> by featureToggle(
        identifierType = SettingIdentifierType.RetailerToken,
        docs = "Enables gap-aware reordering of Complete-Your-Cart product tiles by minimum-add gap coverage. " +
            "Keyed by retailer token for brand cart, side cart, and the post-ATC toast.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-10-06",
        productArea = ProductArea.CART_RECOMMENDATIONS,
    )

    val READ_CART_ANCHORS_FROM_CARTS_ENABLED_261030: ExperimentSetting<Boolean, Token<RETAILER>> by experiment(
        identifierType = SettingIdentifierType.RetailerToken,
        docs = "Reads Complete-Your-Cart anchor products from carts instead of Layout's replicated cart_items " +
            "(true = treatment). Control reads anchors from the replicated cart, which can miss a just-added item. " +
            "Keyed by retailer token for brand cart, side cart and the post-ATC toast.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-30",
        recordAccessInActionMetadata = true,
    )

    val CART_LIST_RECOMMENDATIONS_API_ENABLED_260831: FeatureToggleSetting<Boolean, RetailerSessionData> by featureToggle(
        identifierType = SettingIdentifierType.RetailerTokenInSession,
        docs = "Killswitch for GET /api/v3/layout/cart/list, the unified cart-list recommendations endpoint " +
            "that replaces the monolith's /api/layout/carts/empty-cart and /api/v2/layout/cart-page. When off, " +
            "the endpoint returns an empty ViewLayout without running the cart-recs composition.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-11-30",
        recordAccessInActionMetadata = true,
        productArea = ProductArea.CART_RECOMMENDATIONS,
    )

    val COMPLETE_YOUR_CART_ATC_TOAST_V2_261204: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = SettingIdentifierType.RetailerTokenInSession,
        docs = "V2 of the 'Complete your cart' toast shown after a retailer quick-adds a product to their " +
            "cart. Treatment gets the follow-up improvements; control keeps the V1 toast.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-04",
        recordAccessInActionMetadata = true,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, SESSION_RECORDING_WEB),
    )

    val POST_ATC_TOAST_SHOW_MSRP_261007: FeatureToggleSetting<Boolean, Token<RETAILER>> by featureToggle(
        identifierType = SettingIdentifierType.RetailerToken,
        docs = "Shows the MSRP on post-ATC toast tiles. Off, tiles show only the wholesale price.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-07",
        productArea = ProductArea.CART_RECOMMENDATIONS,
    )
}
