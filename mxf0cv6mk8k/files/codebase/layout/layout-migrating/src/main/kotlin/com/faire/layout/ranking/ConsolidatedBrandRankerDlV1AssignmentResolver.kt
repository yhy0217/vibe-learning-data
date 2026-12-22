package com.faire.layout.ranking

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.search.settings.SearchRecommendationSettings
import com.faire.settings.ExperimentId
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class ConsolidatedBrandRankerDlV1AssignmentResolver @Inject internal constructor(
    private val settings: Settings,
    private val sessionDataProvider: SessionDataProvider,
) {
    fun isEnabled(retailerToken: Token<RETAILER>): Boolean {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get())
        return if (retailerSessionData != null) {
            settings.getAndRecordAssignment(
                retailerSessionData,
                SearchRecommendationSettings.CONSOLIDATED_BRAND_RANKER_DL_V1_261103,
            )
        } else {
            settings.getAndRecordAssignment(
                ExperimentId.fromRetailerToken(retailerToken),
                SearchRecommendationSettings.CONSOLIDATED_BRAND_RANKER_DL_V1_261103,
            )
        }
    }
}
