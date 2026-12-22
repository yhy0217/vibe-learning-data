package com.faire.layout

import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.settings.DiscoveryAppHoldoutSetting.DISCOVERY_APP_HOLDOUT_260915
import com.faire.settings.definitions.ExperimentSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_ANDROID
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_IOS
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.SESSION_RECORDING_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object CatNavLayoutSetting : ObjectSettingsCollectionDefinition(ProductArea.CATEGORY_RESULTS) {
    val CATNAV_INFINITE_SCROLL_WEB_261014: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = SettingIdentifierType.RetailerTokenInSession,
        docs = "A/B experiment for how the web CatNav product grid loads pages beyond the first. When on, " +
            "the grid keeps loading pages automatically as the retailer scrolls. When off, the retailer " +
            "moves between pages with the numbered pager. Retailers are bucketed when they view the 12th " +
            "tile of the grid.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-14",
        recordAccessInActionMetadata = true,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB),
    )

    val CONDENSED_TILES_ON_MOBILE_CAT_NAV_261109: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = SettingIdentifierType.RetailerTokenInSession,
        docs = "When enabled, product tiles in the CatNav product grid render with the condensed variant on the " +
            "retailer iOS and Android apps. Web is unaffected. Retailers are bucketed when they view the first " +
            "product tile of the grid on the apps.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-09",
        recordAccessInActionMetadata = true,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_IOS, RETAILER_ANDROID),
    )

    val CATNAV_REDESIGN_XP_261120: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = SettingIdentifierType.RetailerTokenInSession,
        docs = "A/B experiment for the redesigned web CatNav navigation. When on, logged-in retailer category " +
            "pages show a category bar of square image tiles, breadcrumbs with dropdowns, and a side filter " +
            "drawer instead of the left navigation rail and filters.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-20",
        recordAccessInActionMetadata = true,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, SESSION_RECORDING_WEB),
    )

    val SCROLL_AWAY_FILTER_BAR_MOBILE_261201: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = SettingIdentifierType.RetailerTokenInSession,
        docs = "When enabled, the filter bar on Search and CatNav results scrolls away with the grid on the " +
            "retailer iOS and Android apps. Web is unaffected. Retailers are bucketed when the apps load Search or " +
            "CatNav results. Control leaves the filter bar mode unset, which the apps render as sticky.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-01",
        recordAccessInActionMetadata = true,
        subjectToHoldouts = setOf(DISCOVERY_APP_HOLDOUT_260915),
    )
}
