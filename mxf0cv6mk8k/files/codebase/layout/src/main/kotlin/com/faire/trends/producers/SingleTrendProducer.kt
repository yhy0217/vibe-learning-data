package com.faire.trends.producers

import com.faire.common.Token
import com.faire.common.TokenType.TREND
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.trends.Trend
import com.faire.trends.TrendsComponentsInput
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class SingleTrendProducer @Inject constructor() : Producer {
    @Produces
    fun produces(trendsComponentsInput: TrendsComponentsInput, trendsByToken: Map<Token<TREND>, Trend>): Trend? {
        return trendsByToken[trendsComponentsInput.trendToken]
    }
}
