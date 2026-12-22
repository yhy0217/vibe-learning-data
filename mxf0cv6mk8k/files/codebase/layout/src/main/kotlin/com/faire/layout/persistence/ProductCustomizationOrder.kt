package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION

private const val TOKEN_SEPARATOR = ","

internal object ProductCustomizationOrder {
    fun encodeCustomizationOrder(tokens: List<Token<PRODUCT_CUSTOMIZATION>>): String? {
        if (tokens.size < 2) return null

        return tokens.joinToString(TOKEN_SEPARATOR) { it.id }
    }

    fun <T> sortByCustomizationOrder(
        items: List<T>,
        encodedOrder: String?,
        tokenOf: (T) -> Token<PRODUCT_CUSTOMIZATION>,
    ): List<T> {
        val positionByToken = encodedOrder.orEmpty()
            .split(TOKEN_SEPARATOR)
            .withIndex()
            .associate { (index, token) -> token to index }

        return items.sortedWith(
            compareBy<T>({ positionByToken[tokenOf(it).id] ?: Int.MAX_VALUE }, { tokenOf(it).id }),
        )
    }
}
