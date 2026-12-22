package com.faire.layout.browse_landing_page

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.events.ImpressionsRecorder
import com.faire.proto.data.Image
import com.faire.proto.retailer.RetailerBrandInsight.InsightType
import com.faire.retailers.insights.RetailerBrandInsightsFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Retailer-specific images for the Browse top grid's Brand Updates and Faire Source entries, shared
 * with the Home category pills so both surfaces show the same image. Null keeps the entry's default.
 */
@Singleton
class BrowseTabTopGridInsightImageResolver @Inject internal constructor(
    private val retailerBrandInsightsFetcher: RetailerBrandInsightsFetcher,
) {
    fun brandUpdatesImage(retailerToken: Token<RETAILER>): Image? = fetchFirstInsightImage(retailerToken)

    fun faireSourceImage(retailerToken: Token<RETAILER>): Image? =
        fetchFirstInsightImage(retailerToken, setOf(InsightType.NEW_TO_FAIRE_SOURCE))

    private fun fetchFirstInsightImage(retailerToken: Token<RETAILER>, insightTypes: Set<InsightType>? = null): Image? {
        val firstInsight = retailerBrandInsightsFetcher.getInsightsByCursor(
            cursor = null,
            retailerToken = retailerToken,
            requestId = ImpressionsRecorder.generateRequestId(),
            pageSize = 1,
            insightTypes = insightTypes,
            useSessionIgnoreCache = false,
        ).first.firstOrNull() ?: return null
        return firstInsight.productTiles.firstOrNull()?.bestImage
            ?: firstInsight.cardInformation?.brandProfileImage
    }
}
