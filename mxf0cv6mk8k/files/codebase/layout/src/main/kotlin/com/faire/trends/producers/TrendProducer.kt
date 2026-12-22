package com.faire.trends.producers

import com.faire.common.Token
import com.faire.common.TokenType.TREND
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.trends.Trend
import com.faire.trends.TrendDataFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class TrendProducer @Inject constructor(
    private val trendDataFetcher: TrendDataFetcher,
) : Producer {
    @Produces
    fun produces(trendTokens: List<Token<TREND>>): Map<Token<TREND>, Trend> {
        return trendDataFetcher.getTrendsByToken(trendTokens)
    }
}
