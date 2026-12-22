package com.faire.layout.recommendations

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.flattenRoundRobin

internal object BrandDiversityReorderer {
    fun reorder(
        rankedProductTokens: List<Token<PRODUCT>>,
        brandByProductToken: Map<Token<PRODUCT>, Token<BRAND>>,
    ): List<Token<PRODUCT>> {
        return rankedProductTokens
            .groupBy { brandByProductToken[it] ?: it }
            .values
            .flattenRoundRobin()
    }
}
