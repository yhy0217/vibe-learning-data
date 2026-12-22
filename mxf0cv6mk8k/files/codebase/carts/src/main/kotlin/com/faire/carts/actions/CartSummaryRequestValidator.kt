package com.faire.carts.actions

import com.faire.api.requireRequest
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.nullIfEmpty
import com.faire.common.toToken
import com.faire.proto.carts.LoadStrategy

internal data class ValidatedCartSummaryRequest(
    val brandTokens: List<Token<BRAND>>,
    val isSideCart: Boolean,
    val loadStrategy: LoadStrategy?,
    val shippingAddressToken: Token<ADDRESS>?,
)

internal object CartSummaryRequestValidator {
    fun validateCartSummaryRequest(
        brandTokens: List<String>?,
        isSideCart: Boolean?,
        loadStrategy: LoadStrategy?,
        shippingAddressToken: String? = null,
    ): ValidatedCartSummaryRequest {
        requireRequest(!brandTokens.isNullOrEmpty()) { "No brand tokens provided in request" }

        return ValidatedCartSummaryRequest(
            brandTokens = brandTokens.map { it.toToken() },
            isSideCart = isSideCart ?: false,
            loadStrategy = loadStrategy,
            shippingAddressToken = shippingAddressToken?.nullIfEmpty()?.toToken(),
        )
    }
}
