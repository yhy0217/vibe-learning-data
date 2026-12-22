package com.faire.search_suggestions.producers.typeahead

import com.faire.core.session.RetailerSessionData
import com.faire.layout.LayoutSearchSuggestionSettings.MOBILE_TYPEAHEAD_INDEPENDENT_BRAND_CAP_260812
import com.faire.settings.Settings

/**
 * Whether [MOBILE_TYPEAHEAD_INDEPENDENT_BRAND_CAP_260812] applies. Shared by the app and web paths;
 * off without a retailer session or on the heterogeneous list.
 */
internal object IndependentBrandCapGate {
    const val MAX_RECENT_AND_QUERY_SUGGESTIONS = 6

    fun isEnabled(settings: Settings, retailerSessionData: RetailerSessionData?): Boolean {
        return retailerSessionData != null &&
            !HeterogeneousRankingGate.isEnabled(settings, retailerSessionData) &&
            settings.get(retailerSessionData, MOBILE_TYPEAHEAD_INDEPENDENT_BRAND_CAP_260812)
    }
}
