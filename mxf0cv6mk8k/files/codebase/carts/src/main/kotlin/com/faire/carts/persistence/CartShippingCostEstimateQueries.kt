package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.CART_SHIPPING_COST_ESTIMATE
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object CartShippingCostEstimateQueries :
    EntityWithTokenQueries<
        DbCartShippingCostEstimate,
        CART_SHIPPING_COST_ESTIMATE,
        >(DbCartShippingCostEstimate::class.java) {
    fun getEstimatesForBrandInCart(
        session: ReadSession,
        cartToken: Token<TokenType.CART>,
        brandToken: Token<TokenType.BRAND>,
    ): List<DbCartShippingCostEstimate> {
        return session.createYawnCriteria(DbCartShippingCostEstimateTable) { shippingEstimate ->
            addEq(shippingEstimate.cartToken, cartToken)
            addEq(shippingEstimate.brandToken, brandToken)
        }.list()
    }

    fun getEstimatesForBrandsInCart(
        session: ReadSession,
        cartToken: Token<TokenType.CART>,
        brandTokens: Collection<Token<TokenType.BRAND>>,
    ): List<DbCartShippingCostEstimate> {
        return session.createYawnCriteria(DbCartShippingCostEstimateTable) { shippingEstimate ->
            addEq(shippingEstimate.cartToken, cartToken)
            addIn(shippingEstimate.brandToken, brandTokens)
        }.list()
    }
}
