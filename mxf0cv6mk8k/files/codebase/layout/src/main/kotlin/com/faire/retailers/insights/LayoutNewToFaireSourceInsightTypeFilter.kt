package com.faire.retailers.insights

import com.faire.proto.retailer.RetailerBrandInsight.InsightType

internal object LayoutNewToFaireSourceInsightTypeFilter {
    fun filter(insightTypes: Set<InsightType>?, showNewToFaireSource: Boolean): Set<InsightType>? {
        if (showNewToFaireSource) return insightTypes
        val types = insightTypes ?: InsightType.entries.toSet()
        return types - InsightType.NEW_TO_FAIRE_SOURCE
    }
}
