package com.faire.carts.actions

import com.faire.api.ApiException
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.proto.CartItemProductToken
import com.faire.carts.proto.CartsServiceGetCartItemsProductTokenInCartBlockingServer
import com.faire.carts.proto.GetCartItemsProductTokenInCartRequest
import com.faire.carts.proto.GetCartItemsProductTokenInCartResponse
import com.faire.common.DateTimes
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.CART
import com.faire.misk.authentication.BackendAccess
import com.faire.misk.authentication.LayoutAccess
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(CART)
internal class GetCartItemsProductTokenInCartAction @Inject constructor(
    private val transactor: Transactor,
) : WebAction, CartsServiceGetCartItemsProductTokenInCartBlockingServer {
    @BackendAccess
    @LayoutAccess
    @LogRequest
    override fun GetCartItemsProductTokenInCart(
        request: GetCartItemsProductTokenInCartRequest,
    ): GetCartItemsProductTokenInCartResponse {
        val cartToken = request.token?.toToken<TokenType.CART>() ?: throw ApiException.badRequest("Missing token")
        val addedAfter = request.addedAfter?.let { DateTimes.fromMillis(it) }
        val brandToken = request.brandToken?.toToken<BRAND>()
        val maxResults = request.maxResults?.toInt() ?: Int.MAX_VALUE
        val productTokens = transactor.callPrimaryReadOnly { session ->
            CartItemQueries.getCartItemsProductTokenInCart(session, cartToken, addedAfter, brandToken, maxResults)
        }

        return GetCartItemsProductTokenInCartResponse(
            cartItemProductTokens = productTokens.map { CartItemProductToken(it.productToken.id, it.addedToCartAt.millis) },
        )
    }
}
