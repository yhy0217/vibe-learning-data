package com.faire.carts.actions

import com.faire.api.requireRequestNotNull
import com.faire.carts.CartItemService
import com.faire.carts.proto.CartsServiceUpdateCartItemQuantityBlockingServer
import com.faire.carts.proto.UpdateCartItemQuantityRequest
import com.faire.carts.proto.UpdateCartItemQuantityResponse
import com.faire.common.TokenType.CART
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.CART
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(CART)
internal class UpdateCartItemQuantityAction @Inject constructor(
    private val transactor: Transactor,
    private val cartItemService: CartItemService,
) : WebAction, CartsServiceUpdateCartItemQuantityBlockingServer {
    @BackendAccess
    @LogRequest
    override fun UpdateCartItemQuantity(request: UpdateCartItemQuantityRequest): UpdateCartItemQuantityResponse {
        val cartToken = requireRequestNotNull(request.cartToken) { "cartToken is required" }.toToken<CART>()

        return transactor.callPrimary { session ->
            cartItemService.updateCartItemQuantity(session, cartToken, request.itemQuantities)

            UpdateCartItemQuantityResponse()
        }
    }
}
