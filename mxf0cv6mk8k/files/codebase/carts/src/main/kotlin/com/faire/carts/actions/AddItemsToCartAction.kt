package com.faire.carts.actions

import com.faire.api.requireRequestNotNull
import com.faire.carts.CartsCartManager
import com.faire.carts.SimpleAddItem
import com.faire.carts.proto.AddItemsToCartRequest
import com.faire.carts.proto.AddItemsToCartResponse
import com.faire.carts.proto.CartsServiceAddItemsToCartBlockingServer
import com.faire.common.TokenType.CART
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.CART)
@OpenForTesting
internal class AddItemsToCartAction @Inject constructor(
    private val transactor: Transactor,
    private val cartsCartManager: CartsCartManager,
) : WebAction, CartsServiceAddItemsToCartBlockingServer {

    @Authenticated(services = ["shop-integration"])
    @LogRequest
    override fun AddItemsToCart(
        request: AddItemsToCartRequest,
    ): AddItemsToCartResponse {
        val cartToken = requireRequestNotNull(request.cartToken) { "Missing cartToken" }.toToken<CART>()

        transactor.callPrimary { session ->
            cartsCartManager.addItemsToCart(session, cartToken, request.items.map { SimpleAddItem.fromProto(it) })
        }

        return AddItemsToCartResponse()
    }
}
