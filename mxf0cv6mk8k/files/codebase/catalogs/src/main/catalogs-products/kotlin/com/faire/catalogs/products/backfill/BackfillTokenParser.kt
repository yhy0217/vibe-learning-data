package com.faire.catalogs.products.backfill

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.toToken

internal object BackfillTokenParser {
    inline fun <reified T : TokenType> parse(tokens: String): List<Token<T>> = tokens
        .split(',')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .map { it.toToken<T>() }
}
