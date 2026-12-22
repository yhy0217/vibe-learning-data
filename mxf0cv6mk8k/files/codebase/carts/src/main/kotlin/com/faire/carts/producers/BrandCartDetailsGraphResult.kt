package com.faire.carts.producers

import com.faire.carts.BrandCartDetails
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART

internal data class BrandCartDetailsGraphResult(
    val computedDetailsByBrandCartToken: Map<Token<BRAND_CART>, BrandCartDetails>,
)
