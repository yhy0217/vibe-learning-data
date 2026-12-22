package com.faire.carts.actions

import com.faire.carts.LeanCartService
import com.faire.carts.proto.CartsServiceGetLeanCartsBlockingServer
import com.faire.carts.proto.GetLeanCartsRequest
import com.faire.carts.proto.GetLeanCartsResponse
import com.faire.carts.toLeanCartProto
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.CART
import com.faire.misk.authentication.BackendAccess
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(CART)
internal class GetLeanCartsAction @Inject constructor(
    private val leanCartService: LeanCartService,
) : WebAction, CartsServiceGetLeanCartsBlockingServer {
    @BackendAccess
    @LogRequest
    override fun GetLeanCarts(request: GetLeanCartsRequest): GetLeanCartsResponse {
        val tokens = request.tokens
        if (tokens.isEmpty()) return GetLeanCartsResponse()

        val carts = leanCartService.getLeanCarts(tokens.map { it.toToken() }).mapValues { it.value.toLeanCartProto() }
        return GetLeanCartsResponse(carts = carts)
    }
}
