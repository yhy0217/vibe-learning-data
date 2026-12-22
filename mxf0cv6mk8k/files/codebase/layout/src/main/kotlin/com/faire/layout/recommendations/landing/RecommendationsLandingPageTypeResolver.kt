package com.faire.layout.recommendations.landing

import com.faire.proto.data.RecommendationsLandingPageType
import com.faire.proto.data.RecommendationsLandingPageType.RECOMMENDATIONS_LANDING_PAGE_TYPE_UNKNOWN

internal object RecommendationsLandingPageTypeResolver {
    fun parseRecommendationsLandingPageType(value: String?): RecommendationsLandingPageType? {
        if (value.isNullOrBlank()) return null
        return RecommendationsLandingPageType.entries
            .firstOrNull { it != RECOMMENDATIONS_LANDING_PAGE_TYPE_UNKNOWN && it.name == value.trim() }
    }
}
