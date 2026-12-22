package com.faire.layout.stores_like_yours

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER

interface StoresLikeYoursProductsFetcher {
    fun products(retailerToken: Token<RETAILER>, limit: Int): StoresLikeYoursModuleResult<List<Token<PRODUCT>>>
}
