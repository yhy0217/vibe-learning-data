package com.faire.carts

import com.faire.carts.proto.BrokerageFeeSource
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_BROKERAGE_FEE_ESTIMATE
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

/**
 * Internal event used to sync brokerage fee estimates to carts DB.
 * This is NOT published externally - it's only used internally when monolith
 * calls SetBrokerageFeeEstimates RPC.
 */
data class BrokerageFeeEvent(
    val token: Token<CART_BROKERAGE_FEE_ESTIMATE>,
    val cartToken: Token<CART>,
    val brandToken: Token<BRAND>,
    val sourceVersion: Long,
    val cartItemsHash: String,
    val estimatedBrokerageFeeMinor: Long,
    val currency: CurrencyUnit,
    val source: BrokerageFeeSource,
    val isDeferred: Boolean,
    val lastEstimatedAt: DateTime,
)
