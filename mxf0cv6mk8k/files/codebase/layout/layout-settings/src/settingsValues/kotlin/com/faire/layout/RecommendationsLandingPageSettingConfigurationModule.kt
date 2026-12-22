package com.faire.layout

import com.faire.layout.RecommendationsLandingPageSetting.RECOMMENDATIONS_LANDING_PAGE_RATE_LIMITER_ALLOWED_HITS
import com.faire.layout.RecommendationsLandingPageSetting.RECOMMENDATIONS_LANDING_PAGE_RATE_LIMITER_TIME_WINDOW_MILLIS
import com.faire.settings.configuration.SettingConfigurationModule

internal object RecommendationsLandingPageSettingConfigurationModule :
    SettingConfigurationModule(RecommendationsLandingPageSetting) {
    override fun configureValues() {
        setting(RECOMMENDATIONS_LANDING_PAGE_RATE_LIMITER_ALLOWED_HITS) {
            productionAndStaging { singleValue { 60 } }
        }

        setting(RECOMMENDATIONS_LANDING_PAGE_RATE_LIMITER_TIME_WINDOW_MILLIS) {
            productionAndStaging { singleValue { 60_000 } }
        }
    }
}
