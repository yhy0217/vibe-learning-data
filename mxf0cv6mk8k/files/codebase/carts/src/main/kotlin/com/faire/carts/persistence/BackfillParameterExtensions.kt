package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.mapNotNullToSet
import com.faire.common.toTokenOrNull

internal inline fun <reified T : TokenType> String.splitToTokens(delimiter: String = ","): Set<Token<T>> {
    return split(delimiter).mapNotNullToSet { it.trim().toTokenOrNull() }
}
