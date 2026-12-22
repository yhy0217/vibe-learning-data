package com.faire.carts.actions

import com.faire.carts.persistence.DbCart
import com.faire.carts.proto.CartsServiceCreateCartBlockingServer
import com.faire.carts.proto.CreateCartRequest
import com.faire.carts.proto.CreateCartResponse
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.Transactor
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.CART)
internal class CreateCartAction @Inject constructor(
    private val clock: Clock,
    private val transactor: Transactor,
) : WebAction, CartsServiceCreateCartBlockingServer {
    @BackendAccess
    @EndpointPriority(Priority.CRITICAL)
    @LogRequest
    override fun CreateCart(request: CreateCartRequest): CreateCartResponse {
        val retailerToken = request.retailerToken?.toToken<RETAILER>()
        val cartToken = transactor.callPrimary { session ->
            DbCart.create(
                session = session,
                retailerToken = retailerToken,
                now = clock.currentDateTime(),
                cartToken = Token.generate(),
            ).token
        }
        return CreateCartResponse(token = cartToken.id)
    }
}
