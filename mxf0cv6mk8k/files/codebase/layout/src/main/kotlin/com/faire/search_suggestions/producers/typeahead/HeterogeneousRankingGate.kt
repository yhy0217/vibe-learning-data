package com.faire.search_suggestions.producers.typeahead

import com.faire.core.session.RetailerSessionData
import com.faire.search.SearchCoreSettings.TYPEAHEAD_HETEROGENEOUS_RANKING_261116
import com.faire.settings.Settings

internal object HeterogeneousRankingGate {
    fun isEnabled(
        settings: Settings,
        retailerSessionData: RetailerSessionData?,
        recordAssignment: Boolean = false,
    ): Boolean {
        return retailerSessionData != null &&
            if (recordAssignment) {
                settings.getAndRecordAssignment(retailerSessionData, TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
            } else {
                settings.get(retailerSessionData, TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
            }
    }
}
