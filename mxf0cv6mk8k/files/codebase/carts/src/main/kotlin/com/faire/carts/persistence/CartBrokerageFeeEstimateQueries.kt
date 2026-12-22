package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_BROKERAGE_FEE_ESTIMATE
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object CartBrokerageFeeEstimateQueries :
    EntityWithTokenQueries<DbCartBrokerageFeeEstimate, CART_BROKERAGE_FEE_ESTIMATE>(DbCartBrokerageFeeEstimate::class.java) {

    /**
     * Finds all brokerage fee estimates for a specific brand in a cart.
     * Used when displaying individual brand carts (eg. side carts).
     */
    fun getEstimatesForBrandInCart(
        session: ReadSession,
        cartToken: Token<CART>,
        brandToken: Token<BRAND>,
    ): List<DbCartBrokerageFeeEstimate> {
        return session.createYawnCriteria(DbCartBrokerageFeeEstimateTable) { estimate ->
            addEq(estimate.cartToken, cartToken)
            addEq(estimate.brandToken, brandToken)
        }.list()
    }

    /**
     * Finds brokerage fee estimates for multiple brands in a cart.
     */
    fun getEstimatesForBrandsInCart(
        session: ReadSession,
        cartToken: Token<CART>,
        brandTokens: Collection<Token<BRAND>>,
    ): List<DbCartBrokerageFeeEstimate> {
        return session.createYawnCriteria(DbCartBrokerageFeeEstimateTable) { estimate ->
            addEq(estimate.cartToken, cartToken)
            addIn(estimate.brandToken, brandTokens)
        }.list()
    }
}
