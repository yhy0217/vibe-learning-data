package com.faire.trends

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.TREND
import com.faire.events.ImpressionsRecorder
import com.faire.proto.data.ViewLayout
import com.faire.trends.producers.TrendDetailsLayoutProducerGraph
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutSDUITrendPageFetcher @Inject internal constructor(
    private val trendDetailsPageLayoutProducerGraph: TrendDetailsLayoutProducerGraph,
) {
    fun getTrendDetailsPage(trendToken: Token<TREND>, retailerToken: Token<RETAILER>?): ViewLayout {
        val requestId = ImpressionsRecorder.generateRequestId()
        val trendsComponentsInput = TrendsComponentsInput(
            retailerToken = retailerToken,
            trendToken = trendToken,
        )

        return trendDetailsPageLayoutProducerGraph.produces(
            requestId = requestId,
            viewInstanceIdentifier = trendToken.id,
            trendsComponentsInput = trendsComponentsInput,
        )
    }
}
