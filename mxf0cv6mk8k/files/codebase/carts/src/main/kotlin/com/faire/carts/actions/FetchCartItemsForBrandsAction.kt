package com.faire.carts.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.carts.availability.AvailabilityFilter
import com.faire.carts.persistence.CartQueries
import com.faire.carts.proto.CartsServiceFetchCartItemsForBrandsBlockingServer
import com.faire.carts.proto.FetchCartItemsForBrandsRequest
import com.faire.carts.proto.FetchCartItemsForBrandsResponse
import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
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
internal class FetchCartItemsForBrandsAction @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) : WebAction, CartsServiceFetchCartItemsForBrandsBlockingServer {
    @BackendAccess
    @EndpointPriority(Priority.CRITICAL)
    @LogRequest
    override fun FetchCartItemsForBrands(request: FetchCartItemsForBrandsRequest): FetchCartItemsForBrandsResponse {
        val cartToken = request.token?.toToken<TokenType.CART>() ?: throw badRequest("Missing token")
        val brandTokens = request.brandTokens
        val includeDeleted = request.includeDeleted == true
        val items = transactor.callPrimaryReadOnly { session ->
            val dbCartItems = CartQueries.getCartItemsForBrands(
                session = session,
                cartToken = cartToken,
                brandTokens = brandTokens.map { it.toToken() },
                availabilityFilter = AvailabilityFilter.NONE,
                includeDeleted = includeDeleted,
            )

            wireAdapter.toWire(dbCartItems)
        }
        return FetchCartItemsForBrandsResponse(items = items)
    }
}
