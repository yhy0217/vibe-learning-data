package com.faire.trends.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.trends.Trend
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class TrendProductTokenProducer @Inject constructor() : Producer {
    @Produces
    fun produces(trend: Trend?): List<Token<PRODUCT>> = trend?.productTokens ?: listOf()
}
