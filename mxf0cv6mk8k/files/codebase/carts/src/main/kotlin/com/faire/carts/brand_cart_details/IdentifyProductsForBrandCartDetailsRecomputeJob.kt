package com.faire.carts.brand_cart_details

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.PRODUCT

internal data class IdentifyProductsForBrandCartDetailsRecomputeJob(
    override val entityTokens: Set<Token<PRODUCT>>,
    override val cursor: Token<BRAND_CART>? = null,
) : IdentifyEntitiesForBrandCartDetailsRecomputeJob<PRODUCT>
