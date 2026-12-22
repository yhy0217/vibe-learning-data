package com.faire.carts.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.carts.LeanCartService
import com.faire.carts.proto.CartsServiceGetLeanCartBlockingServer
import com.faire.carts.proto.GetLeanCartRequest
import com.faire.carts.proto.GetLeanCartResponse
import com.faire.carts.toLeanCartProto
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.AnyServiceAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.CART)
@OpenForTesting
internal class GetLeanCartAction @Inject constructor(
    private val leanCartService: LeanCartService,
) : WebAction, CartsServiceGetLeanCartBlockingServer {
    @AnyServiceAccess
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.ALL], optional = true)
    @LogRequest
    override fun GetLeanCart(request: GetLeanCartRequest): GetLeanCartResponse {
        val token = request.token ?: throw badRequest("Missing token")

        val cart = leanCartService.getLeanCart(token.toToken(), request.brandTokens.map { it.toToken() }).toLeanCartProto()
        return GetLeanCartResponse(cart = cart)
    }
}
