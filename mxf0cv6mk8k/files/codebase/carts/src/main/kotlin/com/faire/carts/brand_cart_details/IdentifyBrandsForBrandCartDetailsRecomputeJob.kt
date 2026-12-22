package com.faire.carts.brand_cart_details

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART

internal data class IdentifyBrandsForBrandCartDetailsRecomputeJob(
    override val entityTokens: Set<Token<BRAND>>,
    override val cursor: Token<BRAND_CART>? = null,
) : IdentifyEntitiesForBrandCartDetailsRecomputeJob<BRAND>
