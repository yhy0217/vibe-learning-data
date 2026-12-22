package com.faire.layout.home_feed

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.data.RpcProduct

internal object Xp3StructuredFeedEligibilityResolver {
    fun isEligibleForCompleteYourCart(
        completeYourCartMoreFromBrandProducts: Map<Token<BRAND>, List<RpcProduct>>,
    ): Boolean {
        return completeYourCartMoreFromBrandProducts.values.any { it.isNotEmpty() }
    }
}
