package com.faire.trends

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.TREND
import com.faire.events.RequestDataClass

/**
 * Input parameters for fetching trends components
 * @param retailerToken Token representing the retailer. Null for logged-out users.
 * @param trendToken Token representing the trend details page.
 */
data class TrendsComponentsInput(
    val retailerToken: Token<RETAILER>?,
    val trendToken: Token<TREND>,
) : RequestDataClass
