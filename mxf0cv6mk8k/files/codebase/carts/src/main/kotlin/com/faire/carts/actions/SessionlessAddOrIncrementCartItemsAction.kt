package com.faire.carts.actions

import com.faire.api.requireRequestNotNullOrEmpty
import com.faire.carts.proto.AddOrIncrementCartItemsResponse
import com.faire.carts.proto.CartsServiceSessionlessAddOrIncrementCartItemsBlockingServer
import com.faire.carts.proto.SessionlessAddOrIncrementCartItemsRequest
import com.faire.carts.v2.CartUpdater
import com.faire.carts.v2.ValidatedIncrementItem
import com.faire.common.TokenType.CART
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.CART)
internal class SessionlessAddOrIncrementCartItemsAction @Inject constructor(
    private val cartUpdater: CartUpdater,
) : WebAction, CartsServiceSessionlessAddOrIncrementCartItemsBlockingServer {

    @BackendAccess
    @EndpointPriority(Priority.NORMAL)
    @LogRequest
    override fun SessionlessAddOrIncrementCartItems(
        request: SessionlessAddOrIncrementCartItemsRequest,
    ): AddOrIncrementCartItemsResponse {
        val cartToken = requireRequestNotNullOrEmpty(request.cartToken) { "Missing cartToken" }.toToken<CART>()

        return AddOrIncrementCartItemsResponse(
            updateCartResponse = cartUpdater.sessionlessIncrementCartItems(
                cartToken = cartToken,
                incrementItems = ValidatedIncrementItem.buildValidatedItemsFromProtos(request.items),
            ),
        )
    }
}
