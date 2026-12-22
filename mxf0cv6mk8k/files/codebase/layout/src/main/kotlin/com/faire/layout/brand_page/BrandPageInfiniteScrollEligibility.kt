package com.faire.layout.brand_page

import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.LayoutBrandPageSettings.BRAND_PAGE_GRID_INFINITE_SCROLL_260827
import com.faire.settings.Settings

internal object BrandPageInfiniteScrollEligibility {
    fun isEnabled(settings: Settings, sessionData: SessionData): Boolean {
        return RetailerSessionData.fromSessionData(sessionData)
            ?.let { settings.get(it, BRAND_PAGE_GRID_INFINITE_SCROLL_260827) }
            ?: false
    }
}
