package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.jobqueue.MqJob

internal data class CalculateCartShippingCostEstimationJob(
    val cartToken: Token<CART>,
    val brandToken: Token<BRAND>,
    val brandCartItemTokens: Set<Token<CART_ITEM>>,
) : MqJob
