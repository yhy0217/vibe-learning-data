package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.CartItem
import com.faire.proto.data.FulfilledByFaireBenefitsType

internal object BrandCartFixture {
    fun create(
        token: Token<BRAND_CART> = Token.generate(),
        brandToken: Token<BRAND> = Token.generate(),
        state: BrandCart.State = BrandCart.State.ACTIVE,
        requestedShipDate: Long? = null,
        lastUpdatedByRetailerAt: Long = 1700000000000L,
        lastItemAddedAt: Long = 1700000000000L,
        eligibleForInsider: Boolean = false,
        fulfilledByFaireBenefitsType: FulfilledByFaireBenefitsType? = null,
        items: List<CartItem> = listOf(),
    ): BrandCart {
        return BrandCart(
            token = token.id,
            brandToken = brandToken.id,
            state = state,
            requestedShipDate = requestedShipDate,
            lastUpdatedByRetailerAt = lastUpdatedByRetailerAt,
            lastItemAddedAt = lastItemAddedAt,
            eligibleForInsider = eligibleForInsider,
            fulfilledByFaireBenefitsType = fulfilledByFaireBenefitsType,
            items = items,
        )
    }
}
