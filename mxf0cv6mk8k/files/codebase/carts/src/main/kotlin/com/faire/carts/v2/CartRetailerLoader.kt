package com.faire.carts.v2

import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.ReadSession

internal interface CartRetailerLoader {
    fun loadCartRetailer(retailerToken: Token<RETAILER>): CartRetailer

    /** Loads the retailer that owns [cartToken], for callers that have no retailer session. */
    fun loadCartRetailerForCart(session: ReadSession, cartToken: Token<CART>): CartRetailer
}
