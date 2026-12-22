package com.faire.layout

import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.ExperimentSetting
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType.NoIdentifier
import com.faire.settings.definitions.SettingIdentifierType.RetailerTokenInSession
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_ANDROID
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_IOS
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.SESSION_RECORDING_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object LayoutSearchSuggestionSettings : ObjectSettingsCollectionDefinition(ProductArea.SEARCH) {
    val VERTICAL_TILES_THRESHOLD_PERCENTAGE: ConfigurationSetting<Double, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "Percentage threshold for showing vertical tiles in search results.",
        defaultValue = 70.0,
    )

    val DISABLE_BRAND_PAGE_SEARCH_SUGGESTIONS_260311: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = NoIdentifier,
        docs = "Kill switch to disable the brand page search suggestions endpoint",
        defaultValue = true,
        defaultTestValue = false,
        notifyAfter = "2026-09-11",
        productArea = ProductArea.BRAND_PRODUCT_SEARCH_SUGGESTIONS,
    )

    val BRAND_PAGE_RECENT_SEARCHES_XP_260319: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = "A/B test enabling recent searches in brand page search suggestions",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-09-19",
        productArea = ProductArea.BRAND_PRODUCT_SEARCH_SUGGESTIONS,
        recordAccessInActionMetadata = true,
    )

    val BRAND_PAGE_EMBEDDED_SEARCH_SUGGESTIONS_261203: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = "Enables embedded search suggestions on the brand page in the native retailer Android app.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-03",
        productArea = ProductArea.BRAND_PRODUCT_SEARCH_SUGGESTIONS,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_ANDROID),
    )

    val SEARCH_SUGGESTIONS_BRAND_METADATA_260831: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = "Experiment for brand metadata subtitles in search suggestions",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-28",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_ANDROID, RETAILER_IOS, SESSION_RECORDING_WEB),
        recordAccessInActionMetadata = true,
    )

    val SEARCH_SUGGESTIONS_RECENT_SEARCH_SUBTITLE_261116: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = NoIdentifier,
        docs = "Shows a \"Searched X days ago\" subtitle on recent search suggestions in heterogeneous " +
            "typeahead (TYPEAHEAD_HETEROGENEOUS_RANKING_261116), counted in calendar days in the retailer's time zone.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-16",
    )

    val SEARCH_SUGGESTIONS_RECENT_SEARCH_SUBTITLE_MAX_DAYS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "Recent search suggestions last performed more than this many calendar days ago show no " +
            "\"Searched X ago\" subtitle (SEARCH_SUGGESTIONS_RECENT_SEARCH_SUBTITLE_261116 only).",
        defaultValue = 90,
    )

    val SEARCH_SUGGESTIONS_EMPTY_STATE_MAX_RESULTS_MOBILE: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "Max total results in the search suggestions V3 empty state on mobile.",
        defaultValue = 8,
    )

    val SEARCH_SUGGESTIONS_EMPTY_STATE_MAX_RESULTS_WEB: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "Max total results in the search suggestions V3 empty state on web.",
        defaultValue = 10,
    )

    val SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_MOBILE: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "Max total results in the search suggestions V3 typeahead dropdown on mobile.",
        defaultValue = 13,
    )

    val SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_WEB: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "Max total results in the search suggestions V3 typeahead dropdown on web.",
        defaultValue = 15,
    )

    val SEARCH_SUGGESTIONS_TYPEAHEAD_HETERO_MAX_RESULTS_MOBILE: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "Max total results in the search suggestions V3 typeahead dropdown on mobile when " +
            "TYPEAHEAD_HETEROGENEOUS_RANKING_261116 is enabled. Overrides " +
            "SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_MOBILE for that treatment.",
        defaultValue = 25,
    )

    val SEARCH_SUGGESTIONS_TYPEAHEAD_HETERO_MAX_RESULTS_WEB: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "Max total results in the search suggestions V3 typeahead dropdown on web when " +
            "TYPEAHEAD_HETEROGENEOUS_RANKING_261116 is enabled. Overrides " +
            "SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_WEB for that treatment.",
        defaultValue = 25,
    )

    val SEARCH_SUGGESTIONS_TYPEAHEAD_SHORT_QUERY_LENGTH_THRESHOLD: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "Query length below which SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_BRANDS_SHORT_QUERY applies " +
            "instead of the standard brand cap in the V3 typeahead dropdown (brand metadata XP path only).",
        defaultValue = 4,
    )

    val SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_BRANDS_SHORT_QUERY: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "Max brand results in the V3 typeahead dropdown when the query is shorter than " +
            "SEARCH_SUGGESTIONS_TYPEAHEAD_SHORT_QUERY_LENGTH_THRESHOLD characters (brand metadata XP path only).",
        defaultValue = 3,
    )

    val MOBILE_TYPEAHEAD_INDEPENDENT_BRAND_CAP_260812: FeatureToggleSetting<Boolean, RetailerSessionData> by featureToggle(
        identifierType = RetailerTokenInSession,
        docs = "In the mobile V3 typeahead dropdown, cap recent searches plus query suggestions at a " +
            "combined total and give brand suggestions their own independent cap, instead of letting " +
            "brands consume the shared result budget. Only applies to retailers already on the " +
            "consolidated suggestions layout.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-12",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_ANDROID, RETAILER_IOS),
        recordAccessInActionMetadata = true,
    )

    val BSR_SEARCH_BAR_REFRESH_XP_261126: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = "Experiment for the BSR search bar refresh on web: the web client restyles the search bar " +
            "and suggestion rows, and the blank-query list gets a Recent title. Exposure is recorded by " +
            "the web client when the search bar renders.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-26",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, SESSION_RECORDING_WEB),
        recordAccessInActionMetadata = true,
    )
}
