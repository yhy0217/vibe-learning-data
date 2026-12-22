package com.faire.carts.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.carts.persistence.CartQueries
import com.faire.carts.proto.CartsServiceSetCartActiveBlockingServer
import com.faire.carts.proto.SetCartActiveRequest
import com.faire.carts.proto.SetCartActiveResponse
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.CART
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.Transactor
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(CART)
internal class SetCartActiveAction @Inject constructor(
    private val transactor: Transactor,
) : WebAction, CartsServiceSetCartActiveBlockingServer {
    @BackendAccess
    @EndpointPriority(Priority.CRITICAL)
    @LogRequest
    override fun SetCartActive(request: SetCartActiveRequest): SetCartActiveResponse {
        val token = request.token ?: throw badRequest("Missing token")
        transactor.callPrimary { session ->
            val dbCart = CartQueries.findByToken(session, token.toToken())
            dbCart.active = request.active == true
            session.update(dbCart)
        }
        return SetCartActiveResponse()
    }
}
