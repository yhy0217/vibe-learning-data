package com.faire.layout.homepage.page_generation

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.common.toTokenOrNull

internal object ForceGeneratorRetailerTokenResolver {
    fun resolve(parameters: HomepageForceGeneratorParameters): Set<Token<RETAILER>> {
        val rawRetailerTokens = parameters.retailerTokens
            ?.split(",")
            ?.map { it.trim() }
            ?: return setOf()

        val nonBlankRetailerTokens = rawRetailerTokens.filter { it.isNotEmpty() }
        require(nonBlankRetailerTokens.isNotEmpty()) {
            "retailerTokens must include at least one retailer token when provided"
        }

        return nonBlankRetailerTokens.mapToSet { rawRetailerToken ->
            rawRetailerToken.toTokenOrNull<RETAILER>()
                ?: throw IllegalArgumentException("Invalid retailer token in retailerTokens: $rawRetailerToken")
        }
    }
}
