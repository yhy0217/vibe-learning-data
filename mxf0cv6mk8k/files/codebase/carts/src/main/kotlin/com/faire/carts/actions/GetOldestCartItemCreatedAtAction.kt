package com.faire.carts.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.carts.persistence.DbCartItemTable
import com.faire.carts.proto.CartsServiceGetOldestCartItemCreatedAtBlockingServer
import com.faire.carts.proto.GetOldestCartItemCreatedAtRequest
import com.faire.carts.proto.GetOldestCartItemCreatedAtResponse
import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.CART
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(CART)
internal class GetOldestCartItemCreatedAtAction @Inject constructor(
    private val transactor: Transactor,
) : WebAction, CartsServiceGetOldestCartItemCreatedAtBlockingServer {
    @BackendAccess
    @LogRequest
    override fun GetOldestCartItemCreatedAt(
        request: GetOldestCartItemCreatedAtRequest,
    ): GetOldestCartItemCreatedAtResponse {
        val token = request.token?.toToken<TokenType.CART>() ?: throw badRequest("Missing token")
        val createdAt = transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.cartToken, token)
            }.minValueOf { createdAt }
        }
        return GetOldestCartItemCreatedAtResponse(createdAt = createdAt?.millis)
    }
}
