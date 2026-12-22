package com.faire.product.api

import com.faire.core.session.SessionDataProvider
import com.faire.settings.AntiAbuseSetting
import com.faire.settings.Settings
import com.faire.settings.definitions.RetailerOrBrandOrSessionToken

internal object ProductReviewTeapotRateLimiting {
    fun isEnabled(sessionDataProvider: SessionDataProvider, settings: Settings): Boolean {
        return sessionDataProvider.get()?.let { sessionData ->
            settings.get(
                RetailerOrBrandOrSessionToken.FromSessionData(sessionData),
                AntiAbuseSetting.ENABLE_TEAPOT_RATE_LIMITING_SEARCH_EXPERIENCE_240109,
            )
        } ?: false
    }
}
