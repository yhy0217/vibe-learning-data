package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART_ITEM

/**
 * What a cart update wrote. [cartItemTokensToRefreshByBrandCart] lists the items whose cart item issues the update
 * affects, by brand cart, including items whose quantity is now zero. It is empty for carts without a retailer, whose
 * issues are never recalculated on update.
 */
internal data class CartUpdateWriteResult(
    val resultAndLoggingData: UpdateCartResultAndLoggingData,
    val cartItemTokensToRefreshByBrandCart: Map<Token<BRAND_CART>, Set<Token<CART_ITEM>>>,
)
