package com.faire.layout

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.ExperimentSetting
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.SettingIdentifierType.NoIdentifier
import com.faire.settings.definitions.SettingIdentifierType.RetailerToken
import com.faire.settings.definitions.SettingIdentifierType.RetailerTokenInSession
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_ANDROID
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_IOS
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.SESSION_RECORDING_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.VISITOR_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PRIVATE
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object LayoutSetting : ObjectSettingsCollectionDefinition(ProductArea.LOGGED_IN_HOMEPAGE) {
    val LAYOUT_ELEMENT_DATA_LIMIT_220420: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "Sets an absolute upper limit on how many layout elements are returned by PageLayoutComposers on the" +
            "LayoutApi.",
        defaultValue = 30,
        defaultTestValue = 30,
    )

    val LAYOUT_ELEMENT_DATA_MIN_LIMIT: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "Sets a default minimum limit on the number of layout element data tiles to be displayed.",
        defaultValue = 5,
        defaultTestValue = 1,
    )

    val SDUI_BROWSE_DATA_LOGGING_PARALLELIZE: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "Enable data parallel fetching in LayoutElementDataConverter.populateTokenBasedLayoutElements function.",
        defaultValue = false,
        defaultTestValue = true,
    )

    val PDP_REC_SUBTITLES_261105: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = "When on, PDP recommendation carousels and grids show a subtitle explaining why their products are " +
            "recommended. Assigned on view, only when a module with a new subtitle renders. Existing subtitles " +
            "(e.g. the preorder carousel) are not gated by this setting.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-05",
        productArea = ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS,
        recordAccessInActionMetadata = true,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID),
    )

    val SDUI_APP_FPS_PAGE_SIZE: ConfigurationSetting<Long, RetailerSessionData> by configuration(
        identifierType = RetailerTokenInSession,
        docs = "configure the product page size for filterable paginated section",
        defaultValue = 10L,
        defaultTestValue = 10L,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_ANDROID, RETAILER_IOS, RETAILER_WEB),
    )

    val SIMILAR_PRODUCTS_MAX_PRODUCTS_FROM_SAME_BRAND: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "The maximum number of products under the same brand in similar products recommendation",
        defaultValue = 1,
    )

    val ENABLE_PRODUCTS_YOU_MAY_LIKE_MULTIMODAL_KNN_CACHE_260527: FeatureToggleSetting<Boolean, Token<RETAILER>> by featureToggle(
        identifierType = RetailerToken,
        docs = "When true, enables Redis-backed caching for cart products-you-may-like multimodal KNN lookups.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-01",
    )

    val PYML_REDUCED_SIMILAR_PRODUCTS_FETCH_XP_261125: ExperimentSetting<Boolean, Token<RETAILER>> by experiment(
        identifierType = RetailerToken,
        docs = "Cart and empty-cart products-you-may-like latency experiment. When on, each source product " +
            "requests 20 similar products instead of the homepage ranker maximum, and the other-brand fallback " +
            "runs only when no source product returns KNN results. Assigned at request time once a retailer has " +
            "recently engaged source products, because latency is a primary metric.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-01",
        productArea = ProductArea.CART_RECOMMENDATIONS,
        recordAccessInActionMetadata = true,
    )

    val ENABLE_CART_PAGE_PYML_PRODUCT_TOKENS_CACHE_261124: FeatureToggleSetting<Boolean, Token<RETAILER>> by featureToggle(
        identifierType = RetailerToken,
        docs = "When true, the cart page products-you-may-like carousel reads its product tokens from a 1-day " +
            "per-retailer Redis cache instead of recomputing them on every request.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-01",
    )

    val PSLY_ASSIGNMENT_PLACEHOLDER_261030: FeatureToggleSetting<Boolean, Token<RETAILER>> by featureToggle(
        identifierType = RetailerToken,
        docs = "When true, an eligible retailer whose Popular with Stores Like Yours carousel would not render gets an " +
            "invisible placeholder carrying the XP assignment action at the carousel's position, so control and " +
            "treatment both assign when the retailer scrolls there. When false, no placeholder is emitted.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-30",
        productArea = ProductArea.RECOMMENDATIONS_INFRASTRUCTURE,
    )

    val USE_EMPTY_CART_LAYOUT_COMPILER_260529: FeatureToggleSetting<Boolean, RetailerSessionData> by featureToggle(
        identifierType = RetailerTokenInSession,
        docs = "When true, /api/layout/carts/empty-cart is served by EmptyCartLayoutCompiler (the generic layout " +
            "compiler framework) instead of the legacy EmptyCartPageRecommendationProvider.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-12-01",
        productArea = ProductArea.CART,
    )

    val CATEGORY_PAGE_LAYOUT_CONFIGURATION: ConfigurationSetting<Map<String, List<String>>, SessionData> by configuration(
        identifierType = SettingIdentifierType.RetailerTokenOrLoggedOutInSession,
        docs = "The settings to configure the ranking and presence of category page layouts by navigation pathIdentifier",
        defaultValue = mapOf<String, List<String>>(),
        exposeToPages = exposeToPages(PRIVATE),
        productArea = ProductArea.CATEGORY_PAGE_RECOMMENDATIONS,
    )

    val DISABLE_SDUI_FPS_COMPONENTS_FOR_NAVIGATION_PATH_SUFFIX: ConfigurationSetting<Set<String>, Token<RETAILER>>
        by configuration(
            identifierType = RetailerToken,
            docs = "disables FPS on categories with the given navigation path suffixes",
            defaultValue = setOf(),
            exposeToPages = exposeToPages(PUBLIC, RETAILER_IOS),
        )

    val LAYOUT_COMPILER_PRODUCER_GRAPH_THREAD_POOL_SIZE: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "The size of the thread pool used by LayoutCompilerProducerGraph.",
        defaultValue = 16,
        defaultTestValue = 1,
    )

    val PRODUCT_PAGE_MORE_FROM_BRAND_THREAD_POOL_SIZE: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "The size of the thread pool used by ProductPageMoreFromBrandCarousels",
        defaultValue = 16,
        defaultTestValue = 1,
    )

    val BRAND_PAGE_LAYOUT_COMPOSER_THREAD_POOL_SIZE: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "The size of the thread pool used by BrandPageLayoutComposer",
        defaultValue = 16,
    )

    val LAYOUT_INFERENCE_SERVICE_SHADOW_MODELS:
        ConfigurationSetting<Map<String, List<InferenceServiceShadowModelConfig>>, SessionData>
        by configuration(
            identifierType = SettingIdentifierType.SessionToken,
            docs = """
                A map of surface to shadow inference service pipeline names for layout module.
                These pipelines will write to logs with the inference_mode=SHADOW_TEST tag field.
                When specifying a model with larger scope, ensure that its name is also present earlier in narrower scopes.
                Format of the map is `String of ranking source -> List<InferenceServiceShadowModelConfig>`.
            """.trimIndent(),
            defaultValue = mapOf(),
            productArea = ProductArea.INFERENCE_SERVICE,
        )

    val SHADOW_READ_LAYOUT_SERVICE_PRODUCT_PAGE_260623:
        FeatureToggleSetting<Boolean, SessionData> by featureToggle(
            identifierType = SettingIdentifierType.RetailerTokenOrLoggedOutSessionToken,
            docs = "True if calls to /api/layout/product-page should shadow read by RPC to layout service",
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2026-09-23",
            productArea = ProductArea.PRODUCT_PAGE,
        )

    val SHADOW_READ_LAYOUT_SERVICE_PRODUCT_DETAIL_PAGE_260920:
        FeatureToggleSetting<Boolean, SessionData> by featureToggle(
            identifierType = SettingIdentifierType.RetailerTokenOrLoggedOutSessionToken,
            docs = "True if calls to /api/v2/product/{token} should shadow read by RPC to layout service. " +
                "Distinct from SHADOW_READ_LAYOUT_SERVICE_PRODUCT_PAGE_260623, which covers the SDUI " +
                "product-page layout rather than the PDP response.",
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2026-12-31",
            productArea = ProductArea.PRODUCT_PAGE,
        )

    val SHADOW_READ_LAYOUT_SERVICE_PRODUCT_PROMO_MESSAGES_260921:
        FeatureToggleSetting<Boolean, SessionData> by featureToggle(
            identifierType = SettingIdentifierType.RetailerTokenOrLoggedOutSessionToken,
            docs = "True if calls to /api/product/{token}/product-promo-messages should shadow read by RPC to " +
                "layout service. Distinct from SHADOW_READ_LAYOUT_SERVICE_PRODUCT_DETAIL_PAGE_260920, which " +
                "covers the PDP response rather than the promo messages.",
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2026-12-31",
            productArea = ProductArea.BRAND_PROMOS,
        )

    val SHADOW_READ_LAYOUT_SERVICE_LOGGED_OUT_CATEGORY_PAGE_260814:
        FeatureToggleSetting<Boolean, SessionData> by featureToggle(
            identifierType = SettingIdentifierType.SessionToken,
            docs = "True if calls to /api/layout/category-page should shadow read by RPC to layout service " +
                "for logged-out sessions",
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2026-10-14",
            productArea = ProductArea.LOGGED_OUT_RETAILERS,
        )

    val ENABLE_LOGGED_OUT_C3_HERO_BANNER_261005:
        ExperimentSetting<Boolean, SessionData> by experiment(
            identifierType = SettingIdentifierType.SessionToken,
            docs = "When on, logged-out general C3 category pages render the C2-style marketing hero banner " +
                "instead of the simple text H1. C2 pages are unaffected.",
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2027-01-05",
            productArea = ProductArea.LOGGED_OUT_RETAILERS,
            recordAccessInActionMetadata = true,
        )

    val ENABLE_LOGGED_OUT_C4_HERO_PRODUCT_GRID_261023:
        ExperimentSetting<Boolean, SessionData> by experiment(
            identifierType = SettingIdentifierType.SessionToken,
            docs = "When on, logged-out product-type (C3 + product-type slug) and real C4 category pages render a " +
                "marketing hero banner with a product-image collage if at least 12 distinct live images resolve. " +
                "Assignment is recorded only after those 12 images resolve, so control and treatment share that " +
                "eligible population. When off or when fewer than 12 images resolve, the existing simple text " +
                "header is unchanged.",
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2027-01-23",
            productArea = ProductArea.LOGGED_OUT_RETAILERS,
            recordAccessInActionMetadata = true,
        )

    val ENABLE_REAL_C4_FOR_LOGGED_OUT_FAN_TILES_261026: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = NoIdentifier,
        docs = "When on, the logged-out category page image fan carousel uses real C4 category nodes: C3 pages " +
            "link to real C4 pages (instead of product-type pages), and real C4 pages get a carousel linking to " +
            "their attribute-name pages. Keyed by no identifier because it is read both when the offline global " +
            "layout calculator publishes the real C4 placeholders and at request time.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-04-26",
        productArea = ProductArea.LOGGED_OUT_RETAILERS,
    )

    val SHADOW_READ_LAYOUT_SERVICE_CART_LIST_260903:
        FeatureToggleSetting<Boolean, RetailerSessionData> by featureToggle(
            identifierType = RetailerTokenInSession,
            docs = "True if calls to /api/v2/layout/cart-page should shadow read by RPC to layout service. " +
                "Ramp CART_LIST_RECOMMENDATIONS_API_ENABLED_260831 first, or every comparison diverges.",
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2026-12-03",
            productArea = ProductArea.CART_RECOMMENDATIONS,
        )

    val ENABLE_MARKET_LIST_BUTTON_260914:
        FeatureToggleSetting<Boolean, RetailerSessionData> by featureToggle(
            identifierType = RetailerTokenInSession,
            docs = "Kill switch for the add-to-market-list controls: the button on brand tiles and " +
                "the Faire Market participating banner on the brand page. When off, every brand " +
                "resolves to HIDE_BUTTON and the brand header omits marketListBanner, hiding both " +
                "on all clients.",
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2027-03-14",
            productArea = ProductArea.BRAND_TILE,
            exposeToPages = exposeToPages(PUBLIC, RETAILER_ANDROID, RETAILER_IOS),
        )

    val BRAND_PAGE_GFS_PROMO_CARD_DNH_261027: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = """
            DNH: replace brand-page header Guaranteed Free Shipping info text with a static condensed promo card.
            Backend-only; shipping-details modal and V3 header tag stay unchanged.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-27",
        productArea = ProductArea.BRAND_PAGE_HEADER,
        recordAccessInActionMetadata = true,
    )

    val MFB_SEARCH_MIGRATION_260707: ExperimentSetting<Boolean, RetailerSessionData>
        by experiment(
            identifierType = RetailerTokenInSession,
            docs = "When on, the PDP mini-shop More-From-Brand grid fetches products directly from the " +
                "search service via SearchMoreFromBrandProductsRpc (ranked retrieval with Swing co-purchase, " +
                "apparel similarity, NUX sources, and MultiTower). When off, falls back to the existing " +
                "ProductPageMiniShopLayoutHelper path. Delete once fully rolled out.",
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2026-12-01",
            recordAccessInActionMetadata = true,
            productArea = ProductArea.RECOMMENDATIONS_INFRASTRUCTURE,
            exposeToPages = exposeToPages(PUBLIC),
        )

    val MIGRATE_LOGGED_OUT_PDP_RELATED_PRODUCTS_261022:
        FeatureToggleSetting<Boolean, SessionData> by featureToggle(
            identifierType = SettingIdentifierType.RetailerTokenOrLoggedOutSessionToken,
            docs = "When on, the logged-out product-page similar-products carousel is served by " +
                "LoggedOutProductPageRelatedProductsSduiRecommender (modernized, builds the SDUI carousel " +
                "component directly) instead of the legacy LoggedOutProductPageRelatedProductsRecommender. " +
                "Both recommenders share eligibility and product fetching via " +
                "LoggedOutProductPageRelatedProductsRecommendationService so the rendered carousel is " +
                "functionally identical, and the modern recommender keeps serving the LayoutElement-only " +
                "POST /api/layout/product-page endpoint. Visitor web reads the same value to choose between " +
                "the SDUI and legacy similar-products carousels. Delete this setting and the legacy class once " +
                "fully rolled out.",
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2027-01-22",
            productArea = ProductArea.PRODUCT_PAGE,
            exposeToPages = exposeToPages(PUBLIC, VISITOR_WEB),
        )

    val BRAND_REFINEMENT_PROMO_BANNERS_XP_261215: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = """
            Web experiment for the brand refinement promo styling. The web assigns it when an affected promo banner,
            promo card or label scrolls into view; the backend only reads it. Keep the "Mobile apps" segment at false so
            only web viewers can ever get the treatment.
            Control: matches main exactly.
            Treatment: Insider and Faire Source promo banners and cards render as the shared program promo card. Every
            other promo banner and card icon is black (CORE_ICON_PRIMARY) on its current fill, except icons on the dark
            market fill. Every promo icon that is the discount tag (BOOKMARK_TAG) also gets the discount banner fill
            (PROGRAM_SURFACE_PROMOTION_SECONDARY) as its icon circle, whatever its promo type. Product page Conductor
            discount messaging banners render as the program promo card with that icon circle; other Conductor slots
            are unchanged. The enrolled Insider label icon is black. Promo display text icons carry the black colour
            and the discount banner fill in the payload.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-15",
        productArea = ProductArea.INSIDER,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, SESSION_RECORDING_WEB),
    )
}

data class InferenceServiceShadowModelConfig(
    val pipelineName: String,
    val samplingProbability: Double = 0.00,
    val batchSizeOfAtLeast: Int = 0,
) {
    init {
        require(samplingProbability in 0.0..1.0) {
            "samplingProbability must be between 0.0 and 1.0, but was $samplingProbability"
        }
        require(batchSizeOfAtLeast >= 0) {
            "batchSizeOfAtLeast must be non-negative, but was $batchSizeOfAtLeast"
        }
    }
}

data class IPadGtmBannerConfig(
    val imageUrl: String? = null,
    val ctaLink: String? = null,
    val timesToShow: Int = 0,
)

object DynamicCategoryPageLayoutRankingKeys {
    const val C1_DEFAULT = "C1_DEFAULT"
    const val C1_FOOD_AND_BEV_SPECIFIC = "C1_FOOD_AND_BEV_SPECIFIC"
    const val C1_NAM_RETAILER_STORIES_FEATURED_COLLECTIONS = "C1_NAM_RETAILER_STORIES_FEATURED_COLLECTIONS"

    // This is the path for New Brands/New Products
    const val C1_DEFAULT_PERSONALIZED = "C1_DEFAULT_PERSONALIZED"

    const val C2_APPAREL_SPECIFIC = "C2_APPAREL_SPECIFIC"
    const val C2_FOOD_DRINK_SPECIFIC = "C2_FOOD_DRINK_SPECIFIC"
    const val C2_DEFAULT = "C2_DEFAULT"
    const val C2_DEFAULT_PERSONALIZED = "C2_DEFAULT_PERSONALIZED"
    const val C3_APPAREL_SPECIFIC = "C3_APPAREL_SPECIFIC"
    const val C3_DEFAULT = "C3_DEFAULT"
    const val C3_DEFAULT_PERSONALIZED = "C3_DEFAULT_PERSONALIZED"

    // This is the path for Eco-friendly products
    const val C2_ECO_FRIENDLY = "C2_ECO_FRIENDLY"
    const val C3_ECO_FRIENDLY = "C3_ECO_FRIENDLY"
}
