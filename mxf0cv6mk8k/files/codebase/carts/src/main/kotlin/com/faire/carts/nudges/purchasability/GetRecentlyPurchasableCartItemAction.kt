package com.faire.carts.nudges.purchasability

import com.faire.api.ApiException.Companion.badRequest
import com.faire.carts.proto.CartsServiceGetRecentlyPurchasableCartItemBlockingServer
import com.faire.carts.proto.GetRecentlyPurchasableCartItemRequest
import com.faire.carts.proto.GetRecentlyPurchasableCartItemResponse
import com.faire.common.TokenType.RETAILER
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
import com.faire.webserver.Deadline
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction
import java.util.concurrent.TimeUnit

@Singleton
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
@OpenForTesting
internal class GetRecentlyPurchasableCartItemAction @Inject constructor(
    private val recentlyPurchasableCartItemService: RecentlyPurchasableCartItemService,
) : WebAction, CartsServiceGetRecentlyPurchasableCartItemBlockingServer {

    @BackendAccess
    // A retailer page waits on this call to decide whether to show the back-in-stock alert. At the deadline,
    // carts kills this request's running queries and refuses new ones, so a slow database fails the call
    // instead of holding the page.
    @Deadline(5, TimeUnit.SECONDS)
    @EndpointPriority(Priority.LOW)
    @UserSession(allowedRoles = [UserRole.ALL], optional = true)
    @LogRequest
    override fun GetRecentlyPurchasableCartItem(
        request: GetRecentlyPurchasableCartItemRequest,
    ): GetRecentlyPurchasableCartItemResponse {
        val retailerToken = request.retailerToken?.toToken<RETAILER>()
            ?: throw badRequest("Missing retailerToken")

        return recentlyPurchasableCartItemService
            .findRecentlyPurchasableCartItem(retailerToken)
    }
}
