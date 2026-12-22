package com.faire.carts.filter_sections.aggregations

import com.faire.carts.filter_sections.CartFilters
import com.faire.common.Token
import com.faire.common.TokenType.USER

internal data class CartCollaboratorsAggregationResult(
    val collaboratorUserTokens: Set<Token<USER>>,
    val allRetailerUserTokens: Set<Token<USER>>,
) : AggregationResult {
    override val resultCountsByOptionKey: Map<String, Long> = getResultCounts()

    private fun getResultCounts(): Map<String, Long> {
        return allRetailerUserTokens.associate { userToken ->
            val optionKey = CartFilters.buildOptionKey(CartFilters.USER_KEY_PREFIX, userToken.id)

            // If the retailer has a single user, we don't count them as a collaborator so the filter is not shown
            val resultCount = if (allRetailerUserTokens.size > 1 && userToken in collaboratorUserTokens) 1L else 0L

            optionKey to resultCount
        }
    }
}
