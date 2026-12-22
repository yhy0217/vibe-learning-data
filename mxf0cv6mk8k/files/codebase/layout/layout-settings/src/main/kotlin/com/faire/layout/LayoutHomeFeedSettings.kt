package com.faire.layout

import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.ExperimentSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_ANDROID
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_IOS
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object LayoutHomeFeedSettings : ObjectSettingsCollectionDefinition(ProductArea.LOGGED_IN_HOMEPAGE) {
    val HOMEPAGE_RECENTLY_VIEWED_LAST_K_VISIT_XP_261022: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = SettingIdentifierType.RetailerTokenInSession,
        docs = "When true, homepage Recently Viewed (and its see-more page) builds the visit list from the " +
            "last-K visit SFS+OFS helper (20-day clip, fetch cap 100) instead of click non-features. Cart merge, " +
            "14-day checkout drop, and pre-signup append stay the same. Record assignment on the request even if " +
            "the carousel is hidden.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-22",
        productArea = ProductArea.LOGGED_IN_HOMEPAGE,
        recordAccessInActionMetadata = true,
        exposeToPages = exposeToPages(PUBLIC),
    )

    val HOMEFEED_FPS_PAGE_SIZE: ConfigurationSetting<Long, RetailerSessionData> by configuration(
        identifierType = SettingIdentifierType.RetailerTokenInSession,
        docs = "configure the product page size for filterable paginated section",
        defaultValue = 12L,
        defaultTestValue = 12L,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_ANDROID, RETAILER_IOS),
    )

    val HOMEPAGE_REFRESH_OLD_RETAILER_GENERATION_CAP: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Configures the maximum daily homepage refresh for old retailers",
        defaultValue = 100_000,
    )
}
