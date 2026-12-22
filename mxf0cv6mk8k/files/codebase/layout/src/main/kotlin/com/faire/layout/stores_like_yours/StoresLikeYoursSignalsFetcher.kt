package com.faire.layout.stores_like_yours

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER

data class StoresLikeYoursSignals(
    val storeType: String,
    val chips: List<String>,
)

interface StoresLikeYoursSignalsFetcher {
    fun signals(retailerToken: Token<RETAILER>): StoresLikeYoursModuleResult<StoresLikeYoursSignals>
}
