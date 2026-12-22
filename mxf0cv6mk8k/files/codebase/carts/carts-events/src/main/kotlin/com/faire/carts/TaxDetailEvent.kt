package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.TAX_DETAIL
import org.joda.money.CurrencyUnit

/**
 * Event that is used by the carts service to set tax details.
 */
data class TaxDetailEvent(
    val token: Token<TAX_DETAIL>,
    val cartToken: Token<CART>,
    val sourceVersion: Long,
    val taxType: String?,
    val name: String?,
    val taxableValueCents: Long,
    val description: String?,
    val amountCents: Long,
    val currency: CurrencyUnit,
    val brandToken: Token<BRAND>?,
)
