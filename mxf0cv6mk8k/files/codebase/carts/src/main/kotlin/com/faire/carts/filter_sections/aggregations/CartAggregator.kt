package com.faire.carts.filter_sections.aggregations

import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER

/**
 * For defining logic to compute the possible filter values or aggregations for a retailer's cart.
 */
internal interface CartAggregator {
    fun computeAggregations(retailerToken: Token<RETAILER>, cartToken: Token<CART>): AggregationResult
}
