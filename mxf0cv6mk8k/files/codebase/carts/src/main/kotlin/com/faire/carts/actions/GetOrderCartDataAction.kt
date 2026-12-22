package com.faire.carts.actions

import com.faire.api.requireRequestNotNull
import com.faire.carts.GetOrderCartDataService
import com.faire.carts.proto.CartsServiceGetOrderCartDataBlockingServer
import com.faire.carts.proto.GetOrderCartDataRequest
import com.faire.carts.proto.GetOrderCartDataResponse
import com.faire.carts.toLeanCartProto
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.CHECKOUT)
@OpenForTesting
internal class GetOrderCartDataAction @Inject internal constructor(
    private val getOrderCartDataService: GetOrderCartDataService,
) : WebAction, CartsServiceGetOrderCartDataBlockingServer {
    @BackendAccess
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @EndpointPriority(Priority.CRITICAL)
    @LogRequest
    override fun GetOrderCartData(request: GetOrderCartDataRequest): GetOrderCartDataResponse {
        val cartToken = requireRequestNotNull(request.token?.toToken<CART>()) { "Missing cart token" }
        val brandTokens = request.brandTokens.mapToSet { it.toToken<BRAND>() }
        val orderCartData = getOrderCartDataService.get(
            cartToken = cartToken,
            brandTokens = brandTokens,
            includeOnlySelectedItems = request.includeOnlySelectedItems ?: false,
        )

        return GetOrderCartDataResponse(
            cart = orderCartData.leanCart.toLeanCartProto(),
            items = orderCartData.itemsWithoutProductFields,
            failureReason = orderCartData.cartOrderValidationFailure?.failureReason,
            failedBrandTokens = orderCartData.cartOrderValidationFailure?.failedBrandTokens?.map { it.id } ?: listOf(),
            failureMessageKey = orderCartData.cartOrderValidationFailure?.failureMessageKey,
        )
    }
}
