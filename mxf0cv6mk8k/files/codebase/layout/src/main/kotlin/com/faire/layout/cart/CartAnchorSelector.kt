package com.faire.layout.cart

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE

/**
 * Round-robins a brand cart's products across taxonomy types, returning the whole cart for the
 * caller to truncate.
 */
internal object CartAnchorSelector {
    fun orderAnchors(
        productTokens: List<Token<PRODUCT>>,
        taxonomyTypeTokenByProduct: Map<Token<PRODUCT>, Token<TAXONOMY_TYPE>?>,
    ): List<Token<PRODUCT>> {
        val groups = productTokens
            .groupBy { taxonomyTypeTokenByProduct[it] }
            .entries
            .sortedBy { it.key == null }
            .map { it.value }

        val largestGroupSize = groups.maxOfOrNull { it.size } ?: 0
        return (0 until largestGroupSize).flatMap { position ->
            groups.mapNotNull { group -> group.getOrNull(position) }
        }
    }
}
