package com.faire.trends

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TREND
import com.faire.proto.data.Image

internal data class Trend(
    val token: Token<TREND>,
    val title: String,
    val description: String,
    val headerImage: Image?,
    val productTokens: List<Token<PRODUCT>>,
)
