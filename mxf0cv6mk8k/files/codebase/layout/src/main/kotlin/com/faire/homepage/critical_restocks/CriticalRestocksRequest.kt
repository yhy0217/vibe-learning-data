package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.session.RetailerSessionData

internal data class CriticalRestocksRequest(
    val retailerSessionData: RetailerSessionData,
    val uncapped: Boolean,
    val startedAtNanos: Long,
    val returnRankingDebugInfo: Boolean = false,
) {
    val retailerToken: Token<RETAILER>
        get() = retailerSessionData.retailerToken
}
