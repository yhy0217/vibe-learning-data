package com.faire.layout

import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.proto.layout.CriticalRestocksConfig
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object LayoutCriticalRestocksSettings : ObjectSettingsCollectionDefinition(ProductArea.LOGGED_IN_HOMEPAGE) {
    val HOMEPAGE_CRITICAL_RESTOCKS_ENABLED_261014: FeatureToggleSetting<Boolean, RetailerSessionData> by featureToggle(
        identifierType = SettingIdentifierType.RetailerTokenInSession,
        docs = "Turns on the homepage Critical Restocks carousel and its Ideas For You dedup (true = on). When off, " +
            "the selector returns without any reads, no carousel or spacer renders, and the feed is unfiltered.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-12-28",
        recordAccessInActionMetadata = true,
    )

    val HOMEPAGE_CRITICAL_RESTOCKS_DLV2_RANKING_261201: FeatureToggleSetting<Boolean, RetailerSessionData> by featureToggle(
        identifierType = SettingIdentifierType.RetailerTokenInSession,
        docs = "Ranks the homepage Critical Restocks candidates with the Reorder Hub's consolidated ranker DLV2 " +
            "(true = on). When off, or when the DLV2 call times out or fails, candidates are ranked by due_final. " +
            "Not an experiment arm: it changes the order inside the carousel, not who sees it.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-19",
        recordAccessInActionMetadata = true,
    )

    val HOMEPAGE_CRITICAL_RESTOCKS_CONFIG: ConfigurationSetting<CriticalRestocksConfig, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Thresholds the Critical Restocks selector uses: due-score cutoffs, how many products and brands it needs to show, " +
            "how old scores and POS counts may be, and early-relationship cuts. An unset field uses its " +
            "default in CriticalRestocksThresholds.",
        defaultValue = CriticalRestocksThresholds().toConfig(),
    )
}
