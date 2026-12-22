package com.faire.layout

import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.settings.DiscoveryAppHoldoutSetting.DISCOVERY_APP_HOLDOUT_260915
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.ExperimentSetting
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingHashOverride
import com.faire.settings.definitions.SettingIdentifierType.NoIdentifier
import com.faire.settings.definitions.SettingIdentifierType.RetailerTokenInSession
import com.faire.settings.definitions.SettingIdentifierType.RetailerTokenOrLoggedOutSessionToken
import com.faire.settings.definitions.SettingIdentifierType.SessionToken
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_ANDROID
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_IOS
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.VISITOR_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object LayoutProductDetailPageSettings : ObjectSettingsCollectionDefinition(ProductArea.PRODUCT_PAGE) {
    val MOBILE_PDP_HIDE_ATC_FOOTER_ON_SCROLL_261201: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = """
            Hides the PDP add-to-cart footer when the retailer scrolls past product information in the iOS and
            Android Retailer apps. Clients record assignment in both arms on the first eligible PDP exposure,
            not at app startup.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-01",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_IOS, RETAILER_ANDROID),
    )

    val MOBILE_PDP_PERSISTENT_MIN_TRACKER_261204: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = """
            Shows a persistent post-add-to-cart minimum tracker on the PDP in the iOS and Android Retailer apps
            when the brand already has items in the retailer's cart (Linear project P-APP-5136). Clients record
            assignment in both arms on the first eligible PDP exposure, not at app startup.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-01",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_IOS, RETAILER_ANDROID),
        subjectToHoldouts = setOf(DISCOVERY_APP_HOLDOUT_260915),
    )

    val ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630: FeatureToggleSetting<Boolean, SessionData> by featureToggle(
        identifierType = RetailerTokenOrLoggedOutSessionToken,
        docs = "Enable switch for the product detail page (PDP) read endpoint served by the Layout " +
            "Service. Defaults to false so the extracted endpoint returns an empty response and " +
            "routes nothing live until the PDP extraction is ready to take traffic.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-09-30",
        productArea = ProductArea.PRODUCT_PAGE,
        recordAccessInActionMetadata = true,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID),
    )

    val ENABLE_LAYOUT_VACATION_BANNER_261214: FeatureToggleSetting<Boolean, SessionData> by featureToggle(
        identifierType = RetailerTokenOrLoggedOutSessionToken,
        docs = "Shows the brand vacation (on pause) banner on the PDP from the layout banner endpoint " +
            "(GET /api/v3/layout/brand-page/{brand_token}/banner), and hides the app-built on-pause banner on " +
            "the brand page. Clients do not record assignment themselves; the banner response will tell them " +
            "which setting to assign.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-04-30",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID),
    )

    val MIGRATE_PRODUCT_DETAIL_PAGE_TO_LAYOUT_SERVICE_261016:
        ExperimentSetting<Boolean, RetailerSessionData> by experiment(
            identifierType = RetailerTokenInSession,
            docs = "Do-no-harm experiment for the PDP cutover. When on, retailer clients (web, iOS, Android) call " +
                "the standalone layout service's GET /api/v3/layout/product-detail-page/{token} and " +
                "GET /api/v3/layout/product-promo-messages/{token} directly, instead of the monolith's " +
                "GET /api/v2/product/{token} and GET /api/product/{token}/product-promo-messages. Layout serves " +
                "those endpoints only while ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630 and " +
                "ENABLE_PRODUCT_PROMO_MESSAGES_LAYOUT_260727 are on, so turn both on before assigning treatment. " +
                "Only ramp once SHADOW_READ_LAYOUT_SERVICE_PRODUCT_DETAIL_PAGE_260920 and " +
                "SHADOW_READ_LAYOUT_SERVICE_PRODUCT_PROMO_MESSAGES_260921 show clean diffs.",
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2027-01-31",
            recordAccessInActionMetadata = true,
            exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID),
        )

    val MIGRATE_LOGGED_OUT_PRODUCT_PAGE_LAYOUT_POST_261210: FeatureToggleSetting<Boolean, SessionData> by featureToggle(
        identifierType = SessionToken,
        docs = "Routes eligible logged-out Visitor Web product-page layout requests to POST /api/v3/layout/product-page " +
            "in Layout instead of POST /api/layout/product-page in the monolith. Layout requires an existing visitor " +
            "session. This does not control the v3 GET.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-01",
        recordAccessInActionMetadata = true,
        exposeToPages = exposeToPages(PUBLIC, VISITOR_WEB),
    )

    val PDP_CONTINUE_YOUR_SEARCH_TITLE_MAX_QUERY_LENGTH: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "The longest brand-page search query the PDP \"Continue your search\" carousel title quotes in full. " +
            "A longer query is cut to that length and ends with an ellipsis (…). 0 or less shows the full query.",
        defaultValue = 30,
    )

    val PDP_CONTINUE_YOUR_SEARCH_ENABLED: ConfigurationSetting<Boolean, Unit> by nonTestableConfiguration(
        docs = "Operational kill switch for the PDP \"Continue your search\" carousel. When off, product pages skip " +
            "its extra brand-page search and never read PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL_261027, so no " +
            "carousel renders and no retailer is assigned to the experiment. Turn off if that search adds too " +
            "much load.",
        defaultValue = true,
        productArea = ProductArea.BRAND_PAGE_SEARCH,
    )

    val MOBILE_STATEFUL_ADD_TO_CART_260430: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = """
        Enables stateful ATC on PDP: replaces "View cart" / brand cart navigation with a
        stateful "N in cart" button display when the user already has items, allowing
        quantity/size adjustment inline.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-12-24",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_IOS, RETAILER_ANDROID),
        hashOverride = SettingHashOverride.DifferentAcrossSameSetting("relaunch_261112"),
        subjectToHoldouts = setOf(DISCOVERY_APP_HOLDOUT_260915),
    )

    val IOS_PDP_REWRITE_260326: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = "XP Setting for iOS PDP rewrite",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-12-26",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_IOS),
        hashOverride = SettingHashOverride.DifferentAcrossSameSetting("ios-pdp-rewrite-26-31-relaunch"),
    )

    val IOS_PDP_VIDEO_XP_260810: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = "Enables product videos on the iOS PDP",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-10",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_IOS),
    )

    val MOBILE_PDP_FIND_SIMILAR_CTA_260817: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = """
        Gates the "Find similar" CTA over the PDP hero image, which also replaces the image carousel's dot
        indicator with a numeric counter. Implemented in the mobile apps only, and on iOS for PDP V2 only.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-17",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_IOS, RETAILER_ANDROID),
    )

    val MOBILE_PDP_FIND_SIMILAR_CTA_V2_261026: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = """
        Gates the "Find similar" CTA over the PDP hero image, which also replaces the image carousel's dot
        indicator with a numeric counter. Implemented in the mobile apps only, and on iOS for PDP V2 only.
        Replaces MOBILE_PDP_FIND_SIMILAR_CTA_260817.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-04-26",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_IOS, RETAILER_ANDROID),
    )

    val PDP_BRAND_PROMO_MODAL_XP_261116: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = """
        Retailer web A/B test for the PDP brand discount label. Treatment shows the label as a link that opens
        the brand page promo modal from ProductPromoMessagesResponse.brandPromoModalInfo; control keeps plain
        text. The backend never reads this setting and returns the same response in both arms. Web records
        assignment in both arms only when a BRAND_PROMO or MARKET_PROMO label with modal info is visible.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-16",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB),
    )

    val MOBILE_PDP_BRAND_PROMO_MODAL_XP_261125: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = """
        Retailer iOS and Android A/B test for the PDP brand discount label. Treatment makes the label tappable
        with a trailing chevron and opens the brand page promo modal from
        ProductPromoMessagesResponse.brandPromoModalInfo; control keeps plain text. Separate from
        PDP_BRAND_PROMO_MODAL_XP_261116 so app traffic does not pollute the live web experiment. The backend
        never reads this setting and returns the same response in both arms. Apps record assignment in both
        arms only when a BRAND_PROMO or MARKET_PROMO label with modal info is shown.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-25",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_IOS, RETAILER_ANDROID),
    )
}
