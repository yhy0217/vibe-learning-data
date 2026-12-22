package com.faire.layout

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.proto.layout.StoresLikeYoursArm
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.ExperimentSetting
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.ServiceSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.SettingIdentifierType.NoIdentifier
import com.faire.settings.definitions.SettingIdentifierType.RetailerToken
import com.faire.settings.definitions.SettingIdentifierType.RetailerTokenInSession
import com.faire.settings.definitions.SettingIdentifierType.RetailerTokenOrLoggedOutSessionToken
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_ANDROID
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_IOS
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.SESSION_RECORDING_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.VISITOR_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition
import com.faire.settings.types.DurationValue

object LayoutServiceSetting : ObjectSettingsCollectionDefinition(ProductArea.LOGGED_IN_HOMEPAGE) {
    val PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = SettingIdentifierType.RetailerTokenInSession,
        docs = """
            Enables journey-aware PDP mini-shop recommendations and suppresses cross-brand recommendations
            for eligible retailers. Activate only after the search recency filter and logging variant deploy.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-06",
        productArea = ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS,
        recordAccessInActionMetadata = true,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID, SESSION_RECORDING_WEB),
    )

    val LAYOUT_PRODUCT_MODEL_OUT_OF_BAND_PARENT_THROTTLE_WINDOW by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Enable the product to be updated out of band (value is truncated to whole seconds when scheduling the job)",
        defaultValue = DurationValue.ofMillis(1000),
        defaultTestValue = DurationValue.zero,
    )

    val ADS_SLIDESHOW_SLIDE_DURATION_MS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "How long each image shows on a slideshow ad tile before auto-advancing, in milliseconds.",
        defaultValue = 1500,
        productArea = ProductArea.ADS,
    )

    val LAYOUT_SEARCH_PAGE_FILTERED_COMPONENTS_THREAD_POOL_SIZE: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "The number of threads to use for executing product search graph",
        defaultValue = 32,
        productArea = ProductArea.LAYOUT_SERVICE,
    )

    val LAYOUT_FILTER_SECTIONS_TITLE_EXECUTOR_THREAD_POOL_SIZE: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "The number of threads to use for executing filter sections title graph",
        defaultValue = 5,
        productArea = ProductArea.LAYOUT_SERVICE,
    )

    val LAYOUT_SEARCH_PAGE_PRODUCT_TILES_THREAD_POOL_SIZE: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "The number of threads to use for executing product search graph",
        defaultValue = 32,
        productArea = ProductArea.LOGGED_OUT_RETAILERS,
    )

    val LAYOUT_SEARCH_SUGGESTIONS_EMPTY_PAGE_THREAD_POOL_SIZE: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "The number of threads to use for executing search suggestions empty page graph",
        defaultValue = 32,
        productArea = ProductArea.LAYOUT_SERVICE,
    )

    val LAYOUT_TYPEAHEAD_SEARCH_SUGGESTIONS_THREAD_POOL_SIZE: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "The number of threads to use for executing typeahead search suggestions graph",
        defaultValue = 32,
        productArea = ProductArea.SEARCH_SUGGESTIONS,
    )

    val SEARCH_GRID_END_REFINEMENT_CARDS_260820: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = SettingIdentifierType.RetailerTokenInSession,
        docs = "Experiment to show search refinement cards carousel at the end of the results grid on search page",
        defaultValue = false,
        defaultTestValue = true,
        productArea = ProductArea.LAYOUT_SERVICE,
        notifyAfter = "2027-02-20",
        recordAccessInActionMetadata = true,
        exposeToPages = exposeToPages(PUBLIC, SESSION_RECORDING_WEB, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID),
    )

    val FAIRE_SOURCE_SHOP_PAGE_SIZE: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Default page size for Faire Source shop page pagination",
        defaultValue = 40L,
        defaultTestValue = 3L,
        productArea = ProductArea.FAIRE_SOURCE,
    )

    val FAIRE_SOURCE_ATC_MINI_SHOP_MAX_RECOMMENDATIONS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Maximum number of product recommendations to show in the Faire Source add-to-cart mini shop",
        defaultValue = 12L,
        defaultTestValue = 5L,
        productArea = ProductArea.FAIRE_SOURCE,
    )

    val FAIRE_SOURCE_ATC_MINI_SHOP_RETRIEVAL_OVER_FETCH_MULTIPLIER: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
            Over-fetch multiplier for Faire Source ATC mini shop retrieval.
            We retrieve maxRecommendations * this multiplier products from search,
            then filter out carted products and take the final desired count.
        """.trimIndent(),
        defaultValue = 3L,
        defaultTestValue = 2L,
        productArea = ProductArea.FAIRE_SOURCE,
    )

    val FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_MAX_RECOMMENDATIONS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Maximum number of product recommendations to show in the Faire Source checkout interstitial " +
            "(desktop-only 4x2 grid)",
        defaultValue = 8L,
        defaultTestValue = 8L,
        productArea = ProductArea.FAIRE_SOURCE,
    )

    val FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_RETRIEVAL_OVER_FETCH_MULTIPLIER: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
            Over-fetch multiplier for Faire Source checkout interstitial retrieval.
            We ask search for maxRecommendations * this multiplier products, with the carted products
            already excluded from the request, and keep the first maxRecommendations that have a token.
        """.trimIndent(),
        defaultValue = 3L,
        defaultTestValue = 2L,
        productArea = ProductArea.FAIRE_SOURCE,
    )

    val FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_MAX_ANCHOR_PRODUCTS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
            Maximum number of carted products sent to search as anchors for the Faire Source checkout interstitial,
            most recently carted first. Every non-checked-out carted product is still excluded from the results
            regardless of this cap.
        """.trimIndent(),
        defaultValue = 10L,
        defaultTestValue = 10L,
        productArea = ProductArea.FAIRE_SOURCE,
    )

    val MISSION_EXECUTION_THREAD_POOL_SIZE: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "The number of threads to use for executing the mission execution producer graph",
        defaultValue = 3,
        defaultTestValue = 1,
        productArea = ProductArea.SEARCH_SUGGESTIONS,
    )

    val ENABLE_SEARCH_MISSIONS_DYNAMO_EVENT_CONSUMER_260415: FeatureToggleSetting<Boolean, Token<RETAILER>> by featureToggle(
        identifierType = SettingIdentifierType.RetailerToken,
        docs = "Enables the SearchMissionsDynamoChangeEventConsumer to process DynamoDB change events " +
            "from the search_missions table, keyed per retailer",
        defaultValue = false,
        defaultTestValue = true,
        productArea = ProductArea.LAYOUT_SERVICE,
        notifyAfter = "2027-04-15",
    )

    val ENABLE_SEARCH_MISSIONS_EMAIL_CANDIDATES_261022: FeatureToggleSetting<Boolean, Token<RETAILER>> by featureToggle(
        identifierType = SettingIdentifierType.RetailerToken,
        docs = "Enables SearchMissionsDynamoChangeEventConsumer to publish a SearchMissionEmailCandidateJob " +
            "when a retailer's search missions change and include missions without an email candidate",
        defaultValue = false,
        defaultTestValue = true,
        productArea = ProductArea.SEARCH,
        notifyAfter = "2027-04-22",
    )

    val ENABLE_SEARCH_MISSIONS_EMAIL_SEND_261117: FeatureToggleSetting<Boolean, Token<RETAILER>> by featureToggle(
        identifierType = SettingIdentifierType.RetailerToken,
        docs = "Enables SearchMissionEmailCandidateJobHandler to enqueue SEARCH_MISSIONS_EMAIL for a retailer " +
            "with the search mission email candidates it just wrote",
        defaultValue = false,
        defaultTestValue = true,
        productArea = ProductArea.SEARCH,
        notifyAfter = "2027-05-17",
    )

    val ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_IN_LAYOUT_261202:
        FeatureToggleSetting<Boolean, Token<TAXONOMY_TYPE>> by featureToggle(
            identifierType = SettingIdentifierType.TaxonomyTypeToken,
            docs = """
            Enables the Dynamo localization read path for taxonomy types in layout. When off, reads use the CRDB
            localized data tables.
            """.trimIndent(),
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2027-06-02",
            productArea = ProductArea.TRANSLATIONS,
        )

    val ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_LAYOUT_261202:
        FeatureToggleSetting<Boolean, Token<TAXONOMY_ATTRIBUTE>> by featureToggle(
            identifierType = SettingIdentifierType.TaxonomyAttributeToken,
            docs = """
            Enables the Dynamo localization read path for taxonomy attributes in layout. When off, reads use the
            CRDB localized data tables.
            """.trimIndent(),
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2027-06-02",
            productArea = ProductArea.TRANSLATIONS,
        )

    val ENABLE_LAYOUT_GENERATION_JOBS_REQUESTED_EVENT_CONSUMER: ServiceSetting<Boolean> by serviceConfiguration(
        docs = "Enables LayoutGenerationJobsRequestedEventConsumer in the layout service to enqueue " +
            "homepage and category page refresh jobs from monolith-published events. " +
            "When disabled, the consumer drops the event without doing any work. " +
            "Uses KubernetesPodName identifier so the setting can be scoped per region via serviceAudience.",
        defaultValue = false,
        defaultTestValue = true,
        productArea = ProductArea.LAYOUT_SERVICE,
    )

    val ENABLE_BRAND_CATNAV_NODE_IMAGES: ServiceSetting<Boolean> by serviceConfiguration(
        docs = "Enables attaching precomputed images to brand category-navigation nodes read from the" +
            "brand_catnav_node_image dataset. Gated so it can ship before the dataset is populated.",
        defaultValue = false,
        defaultTestValue = true,
        productArea = ProductArea.BRAND_PAGE,
    )

    val ENABLE_SPLIT_IMAGE_BANNER_SDUI_TRENDS_261023: ExperimentSetting<Boolean, SessionData> by experiment(
        identifierType = RetailerTokenOrLoggedOutSessionToken,
        docs = """
            When enabled, TrendDetailsBannerComponentProducer emits splitImageBannerComponent
            instead of the legacy BannerComponent.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-12-01",
        productArea = ProductArea.TRENDS,
        recordAccessInActionMetadata = true,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID),
    )

    val ENABLE_SPLIT_IMAGE_BANNER_SDUI_INSIDER_260720: ExperimentSetting<Boolean, SessionData> by experiment(
        identifierType = RetailerTokenOrLoggedOutSessionToken,
        docs = """
            When enabled, InsiderShoppingPageUpsellBannerRecommender emits splitImageBannerComponent
            instead of BannerComponent.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-12-01",
        productArea = ProductArea.LAYOUT_SERVICE,
        recordAccessInActionMetadata = true,
    )

    val ENABLE_LOGGED_OUT_DISCOVER_SDUI_261208: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Enables incremental migration of logged-out Discover components to SDUI in QA environments. " +
            "Currently only the hero banner uses this setting.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-08",
        productArea = ProductArea.SEO,
    )

    val HIDE_MISMATCHED_DISCOVER_BRAND_CAROUSEL_XP_261207: ExperimentSetting<Boolean, SessionData> by experiment(
        identifierType = SettingIdentifierType.SessionToken,
        docs = """
            Do-no-harm experiment for the discover page brand carousel. Only sessions whose featured (refP)
            product belongs to a different brand than the carousel's brand are assigned.
            CONTROL: show the brand carousel.
            TREATMENT: hide the brand carousel so the regular discover page renders.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-08",
        recordAccessInActionMetadata = true,
        productArea = ProductArea.LOGGED_OUT_RETAILERS,
    )

    val INSIDER_GLOBAL_SEARCH_BANNER_XP_260911: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = SettingIdentifierType.RetailerTokenInSession,
        docs = "A/B test for the Insider shop/value-prop banner on global search results.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-11",
        productArea = ProductArea.INSIDER,
        recordAccessInActionMetadata = true,
    )

    val FAIRE_SOURCE_GLOBAL_SEARCH_MESSAGING_BANNER_261020:
        FeatureToggleSetting<Boolean, RetailerSessionData> by featureToggle(
            identifierType = SettingIdentifierType.RetailerTokenInSession,
            docs = """
                When enabled, FaireSourceSearchBannerProvider renders the Faire Source global search banner as a
                messagingBannerComponent (program intercept strip) instead of the legacy alertBannerComponent.
                Client app versions are gated through audience criteria.
            """.trimIndent(),
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2027-01-20",
            productArea = ProductArea.FAIRE_SOURCE,
            recordAccessInActionMetadata = true,
        )

    val STORES_LIKE_YOURS_XP_261126: ExperimentSetting<StoresLikeYoursArm, SessionData> by experiment(
        identifierType = SettingIdentifierType.SignUpSessionToken,
        docs = """
            A/B/C test for the Stores Like Yours homepage banner and Hub, for new and Opening Soon retailers on web.
            Control keeps the existing feed, XP 1 shows the banner with signal chips, XP 2 shows the banner with
            matched-store copy. Bucketed by the sign-up session token, which resolves to the retailer token for
            logged-in retailers, so the arm stays stable from the sign-up flow into later sessions.
            https://linear.app/faire/project/stores-like-yours-are-buying-this-social-proof-77db080aa49d
            https://app.notion.com/p/faire/WIP-Stores-Like-Yours-4212efb5c25a81bbb12dd8f530cf2b86
            Retailers outside the experiment's traffic read UNKNOWN, which shows nothing and does no work.
        """.trimIndent(),
        defaultValue = StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_UNKNOWN,
        defaultTestValue = StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS,
        notifyAfter = "2027-03-01",
        productArea = ProductArea.LOGGED_IN_HOMEPAGE,
        recordAccessInActionMetadata = true,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB),
    )

    val SDUI_LAYOUT_SIZED_TILES_XP_261026: ExperimentSetting<Boolean, SessionData> by experiment(
        identifierType = RetailerTokenOrLoggedOutSessionToken,
        docs = "[Android] Compose SDUI tiles without measuring them first, sizing their images from layout",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-04",
        productArea = ProductArea.SDUI,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_ANDROID),
    )

    val ENABLE_ACTIVE_RETAILER_HOMEPAGE_FORCE_GENERATION: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Run LayoutActiveRetailerHomepageForceGeneratorTaskV2 and " +
            "LayoutActiveRetailerCategoryPageForceGeneratorBackfill" +
            " when this setting is on. Contact #pod-discovery-recommendations if you want to run this task.",
        defaultValue = true,
    )

    val RENDERABLE_PRODUCT_TILE_GRAPH_SHADOW_READ_XP_261207: ExperimentSetting<Boolean, SessionData> by experiment(
        identifierType = SettingIdentifierType.RetailerTokenOrLoggedOutInSession,
        docs = "Treatment also runs the product tile enrichment and rendering graphs in shadow mode so their " +
            "output and latency can be compared with the existing path. The result is never served.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-07",
        productArea = ProductArea.PRODUCT_TILE,
    )

    val SIMILAR_PRODUCTS_GRID_PRODUCT_COUNT_260217: ConfigurationSetting<Int, RetailerSessionData> by configuration(
        identifierType = RetailerTokenInSession,
        docs = "The maximum number of products in the PDP similar products carousel (web and mobile)",
        defaultValue = 30,
        defaultTestValue = 30,
    )

    val PDP_MINI_SHOP_PRIORITIZE_MORE_FROM_BRAND_GRID_260629: ExperimentSetting<Boolean, RetailerSessionData>
        by experiment(
            identifierType = RetailerTokenInSession,
            docs = """
                When on, the PDP mini shop always keeps the more-from-brand grid and fills it toward its target size:
                if deduplicating the grid against the same-brand carousel (collection or brand bestsellers) would leave
                the grid incomplete, the carousel is dropped instead and the grid keeps its full token set. When off,
                the grid is deduplicated against the carousel and dropped when the dedup empties it (legacy behavior).
            """.trimIndent(),
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2026-09-29",
            productArea = ProductArea.RETAILER_LAYOUT_ELEMENTS,
            recordAccessInActionMetadata = true,
        )

    val PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL_261027: ExperimentSetting<Boolean, RetailerSessionData>
        by experiment(
            identifierType = RetailerTokenInSession,
            docs = """
                When on, a product page reached from a submitted brand-page search shows a "Continue your search"
                carousel above the mini shop: the same brand-page search rerun for the product's brand, without the
                current product. The mini shop then drops the products this carousel shows. Assigned on view, only on
                product pages whose layout request carries a valid brand page search context and whose rerun search
                leaves enough products for the carousel: treatment when the carousel is viewed, control when an
                invisible component in the same slot, directly above the mini shop, is viewed.
            """.trimIndent(),
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2027-01-27",
            productArea = ProductArea.BRAND_PAGE_SEARCH,
            recordAccessInActionMetadata = true,
            exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID),
        )

    val PDP_MINI_SHOP_BRAND_BESTSELLERS_GATE_ENABLED: ConfigurationSetting<Boolean, Unit>
        by nonTestableConfiguration(
            docs = "Operational kill switch for MiniShopBrandBestsellersCarouselGate.evaluate(). When off, " +
                "evaluate() returns ineligible immediately, skipping the retailer-order-history read and the " +
                "SearchBrandProducts RPC, so the collection carousel keeps the PDP mini-shop slot.",
            defaultValue = true,
            productArea = ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS,
        )

    val SERVER_DRIVEN_UI_TEST_MODE_ENABLED_240314: FeatureToggleSetting<Boolean, Unit>
        by featureToggle(
            identifierType = NoIdentifier,
            docs = "Controls whether test mode should be enabled. CAUTION: This will make the background of +" +
                "LayoutElements red for testing purposes, should never be true on production.",
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2027-01-01",
            exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_ANDROID, RETAILER_IOS, VISITOR_WEB),
        )

    val RENAME_REORDER_HUB_260324: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = SettingIdentifierType.RetailerTokenInSession,
        docs = """
            Experiment to rename the Reorder tab/page to 'Buy again'.

            Notion: https://www.notion.so/faire/Reorder-Hub-Rename-Reorder-to-Buy-again-0852efb5c25a8200ab3e01999d63b580
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        productArea = ProductArea.REORDER_HUB,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID),
        notifyAfter = "2026-05-23",
        deprecatedMessage = "Experiment concluded and rolled back. The Reorder Hub is always labeled 'Reorder'. " +
            "This setting can be deleted after confirming no backend code still checks it.",
    )

    val MIGRATE_HOMEPAGE_API_LAYOUT_SERVICE_260310: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = "Migrate the top of the fold homepage to layout service",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-09-10",
        recordAccessInActionMetadata = true,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID),
    )

    val ENABLE_BRAND_REVIEW_BANNER_RECOMMENDER_WRITES_BY_RETAILER_260507:
        FeatureToggleSetting<Boolean, Token<RETAILER>> by featureToggle(
            identifierType = RetailerToken,
            docs = "Per-retailer gate for writes in BrandReviewMobileHomepageBannerRecommender flows: " +
                "recordRequest in RealReviewRecommendationRequestRateLimiter and " +
                "resetMilestoneCount in LeanUserMilestonesService. " +
                "This setting allows testers to override their retailer tokens to verify behavior manually.",
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2026-06-07",
        )

    val MIGRATE_CATEGORY_AND_BROWSE_PAGE_TO_LAYOUT_SERVICE_260429:
        ExperimentSetting<Boolean, RetailerSessionData> by experiment(
            identifierType = RetailerTokenInSession,
            docs = "Migrate the category and browse page to layout service",
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2026-10-29",
            productArea = ProductArea.CATEGORY_RESULTS,
            recordAccessInActionMetadata = true,
            exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID),
        )

    val MIGRATE_BROWSE_TAB_TO_LAYOUT_SERVICE_260910:
        ExperimentSetting<Boolean, RetailerSessionData> by experiment(
            identifierType = RetailerTokenInSession,
            docs = "When on, retailer clients (iOS, Android) call the standalone layout service's " +
                "GET /api/v3/layout/browse-tab endpoint directly for the mobile Browse tab, instead of the " +
                "monolith's GET /api/v2/layout/browse-landing-page endpoint. Older clients keep calling v2, " +
                "which proxies to GetBrowseTabSDUI. Keep the app-version audience until min supported " +
                "app versions reach 26.37.0, then remove the monolith v2 endpoint.",
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2026-12-15",
            productArea = ProductArea.NAVIGATION_TREE_UX,
            recordAccessInActionMetadata = true,
            exposeToPages = exposeToPages(PUBLIC, RETAILER_IOS, RETAILER_ANDROID),
        )

    val MIGRATE_MARKET_HERO_BANNER_HOMEPAGE_RECOMMENDER_260624:
        FeatureToggleSetting<Boolean, RetailerSessionData> by featureToggle(
            identifierType = RetailerTokenInSession,
            docs = "When on, the markets homepage hero banner is served by " +
                "MarketHeroBannerHomepageSduiProducerRecommender (modernized, builds SDUI components directly) " +
                "instead of the legacy MarketHeroBannerHomepageRecommender. Both recommenders share data " +
                "fetching via MarketHeroBannerRecommendationService so the rendered banner is functionally identical.",
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2026-09-24",
            productArea = ProductArea.LOGGED_IN_HOMEPAGE,
        )

    val LAYOUT_PDP_MINI_SHOP_BRAND_HEADER_USE_COMPONENT_RECOMMENDER_260714:
        FeatureToggleSetting<Boolean, RetailerSessionData> by featureToggle(
            identifierType = RetailerTokenInSession,
            docs = "When on, the product-page mini-shop brand header is served by " +
                "ProductPageMiniShopBrandHeaderSduiProducerRecommender (modernized, builds the SDUI HeaderComponent " +
                "directly) instead of the legacy ProductPageMiniShopBrandHeaderRecommender. Both recommenders " +
                "reuse the shared business logic on ProductPageMoreFromBrandHeaderElementProvider so the " +
                "rendered header is functionally identical. Delete this setting and the legacy class once " +
                "fully rolled out.",
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2026-10-14",
            productArea = ProductArea.PRODUCT_PAGE,
        )

    val MIGRATE_BRAND_REVIEW_MOBILE_HOMEPAGE_BANNER_RECOMMENDER_260627:
        FeatureToggleSetting<Boolean, RetailerSessionData> by featureToggle(
            identifierType = RetailerTokenInSession,
            docs = "When on, the mobile homepage brand review banner is served by " +
                "BrandReviewMobileHomepageBannerSduiRecommender (modernized, builds SDUI components directly) " +
                "instead of the legacy BrandReviewMobileHomepageBannerRecommender. Both recommenders share " +
                "data fetching via BrandReviewMobileHomepageBannerRecommendationService and render via " +
                "BrandReviewBannerComponentFactory so the rendered banner is functionally identical.",
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2026-09-25",
            productArea = ProductArea.LOGGED_IN_HOMEPAGE,
        )
}
