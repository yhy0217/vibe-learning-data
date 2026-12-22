package com.faire.catalogs.products.backfill

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.toToken

private const val LIST_DELIMITER = ','
private const val COUNT_DELIMITER = ':'

internal object CustomizationBackfillParameterParser {
    fun <T : TokenType> parseTokens(tokens: String): List<Token<T>> = splitList(tokens).map { it.toToken<T>() }

    fun <T : TokenType> parseCountsByToken(pairs: String): Map<Token<T>, Long> {
        val entries = splitList(pairs).map { pair ->
            val parts = pair.split(COUNT_DELIMITER).map { it.trim() }
            val count = parts.getOrNull(1)?.toLongOrNull()
            require(parts.size == 2 && parts[0].isNotEmpty() && count != null && count >= 0) {
                "Expected token:value with a non-negative value but got \"$pair\""
            }
            parts[0].toToken<T>() to count
        }
        val countsByToken = entries.toMap()
        require(countsByToken.size == entries.size) { "Each token may appear only once in \"$pairs\"" }
        return countsByToken
    }

    private fun splitList(values: String): List<String> = values
        .split(LIST_DELIMITER)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
}
