package com.faire.layout

import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object RecommendationsLandingPageSetting : ObjectSettingsCollectionDefinition(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE) {
    val RECOMMENDATIONS_LANDING_PAGE_RATE_LIMITER_ALLOWED_HITS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Number of GET /api/v3/layout/recommendations-landing-page requests a single retailer may make per " +
            "RECOMMENDATIONS_LANDING_PAGE_RATE_LIMITER_TIME_WINDOW_MILLIS before receiving 429 Too Many Requests.",
        defaultValue = 60,
    )

    val RECOMMENDATIONS_LANDING_PAGE_RATE_LIMITER_TIME_WINDOW_MILLIS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Sliding window, in milliseconds, over which RECOMMENDATIONS_LANDING_PAGE_RATE_LIMITER_ALLOWED_HITS " +
            "is counted per retailer.",
        defaultValue = 60_000,
    )
}
