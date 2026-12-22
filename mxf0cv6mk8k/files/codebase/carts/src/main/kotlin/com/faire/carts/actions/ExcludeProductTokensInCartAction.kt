package com.faire.carts.actions

import com.faire.api.ApiException
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.proto.CartsServiceExcludeProductTokensInCartBlockingServer
import com.faire.carts.proto.ExcludeProductTokensInCartRequest
import com.faire.carts.proto.ExcludeProductTokensInCartResponse
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.CART
import com.faire.misk.authentication.LayoutAccess
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(CART)
internal class ExcludeProductTokensInCartAction @Inject constructor(
    private val transactor: Transactor,
) : WebAction, CartsServiceExcludeProductTokensInCartBlockingServer {
    @LayoutAccess
    @LogRequest
    override fun ExcludeProductTokensInCart(
        request: ExcludeProductTokensInCartRequest,
    ): ExcludeProductTokensInCartResponse {
        val cartToken = request.cartToken?.toToken<TokenType.CART>() ?: throw ApiException.badRequest("Missing cartToken")
        val candidateTokens = request.productTokens.map { it.toToken<TokenType.PRODUCT>() }
        if (candidateTokens.isEmpty()) {
            return ExcludeProductTokensInCartResponse(productTokens = listOf())
        }
        val brandToken = request.brandToken?.toToken<BRAND>()

        val inCart = transactor.callPrimaryReadOnly { session ->
            CartItemQueries.findProductTokensInCart(
                session = session,
                cartToken = cartToken,
                productTokens = candidateTokens,
                brandToken = brandToken,
            )
        }
        val excluded = candidateTokens - inCart

        return ExcludeProductTokensInCartResponse(
            productTokens = excluded.map { it.id },
        )
    }
}
