package com.faire.catalogs.inventory.service

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION

internal object BulkOnHandUpdateChunker {
    fun <V> chunk(
        valuesByOptionToken: Map<Token<PRODUCT_OPTION>, V>,
        productTokenByOptionToken: Map<Token<PRODUCT_OPTION>, Token<PRODUCT>>,
        chunkSize: Int,
    ): List<Map<Token<PRODUCT_OPTION>, V>> {
        require(chunkSize > 0) { "chunkSize must be positive" }

        val optionTokensByProduct = valuesByOptionToken.keys.groupBy { optionToken ->
            productTokenByOptionToken.getValue(optionToken)
        }
        val chunks = mutableListOf<Map<Token<PRODUCT_OPTION>, V>>()
        var currentChunk = linkedMapOf<Token<PRODUCT_OPTION>, V>()
        for (optionTokens in optionTokensByProduct.values) {
            if (currentChunk.isNotEmpty() && currentChunk.size + optionTokens.size > chunkSize) {
                chunks.add(currentChunk)
                currentChunk = linkedMapOf()
            }
            for (optionToken in optionTokens) {
                currentChunk[optionToken] = valuesByOptionToken.getValue(optionToken)
            }
        }
        if (currentChunk.isNotEmpty()) {
            chunks.add(currentChunk)
        }
        return chunks
    }
}
