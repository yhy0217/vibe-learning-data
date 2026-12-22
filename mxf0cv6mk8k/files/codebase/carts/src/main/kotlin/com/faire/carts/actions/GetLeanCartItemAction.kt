package com.faire.carts.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.proto.CartsServiceGetLeanCartItemBlockingServer
import com.faire.carts.proto.GetLeanCartItemRequest
import com.faire.carts.proto.GetLeanCartItemResponse
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.Transactor
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.CART)
@OpenForTesting
internal class GetLeanCartItemAction @Inject constructor(
    private val transactor: Transactor,
) : WebAction, CartsServiceGetLeanCartItemBlockingServer {
    @BackendAccess
    @LogRequest
    override fun GetLeanCartItem(request: GetLeanCartItemRequest): GetLeanCartItemResponse {
        val token = request.token ?: throw badRequest("Missing token")
        val item = transactor.callPrimaryReadOnly { session ->
            CartItemQueries.findByToken(session, token.toToken()).toLeanCartItemProto()
        }
        return GetLeanCartItemResponse(item = item)
    }
}
