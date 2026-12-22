package com.faire.carts.v2

import com.faire.common.Token
import com.faire.common.TokenType.BRAND

internal interface CartBrandLoader {
    fun loadCartBrands(brandTokens: Collection<Token<BRAND>>, allowStale: Boolean): Map<Token<BRAND>, CartBrand>
}
