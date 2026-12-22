package com.faire.carts.actions

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.requireRequestNotNullOrEmpty
import com.faire.carts.CartsCartManager.UpdatingUserToken
import com.faire.carts.proto.AddOrIncrementCartItemsRequest
import com.faire.carts.proto.AddOrIncrementCartItemsResponse
import com.faire.carts.proto.CartsServiceAddOrIncrementCartItemsBlockingServer
import com.faire.carts.sessions.CurrentSessionInfo
import com.faire.carts.sessions.RetailerSessionInfo
import com.faire.carts.v2.CartUpdater
import com.faire.carts.v2.ValidatedIncrementItem
import com.faire.common.TokenType.CART
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole.RETAILER
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.CART)
@OpenForTesting
internal class AddOrIncrementCartItemsAction @Inject constructor(
    private val currentSessionInfoProvider: ActionScopedOptional<CurrentSessionInfo>,
    private val sessionDataProvider: SessionDataProvider,
    private val cartUpdater: CartUpdater,
) : WebAction, CartsServiceAddOrIncrementCartItemsBlockingServer {

    @BackendAccess
    @UserSession(allowedRoles = [RETAILER])
    @EndpointPriority(Priority.NORMAL)
    @LogRequest
    override fun AddOrIncrementCartItems(
        request: AddOrIncrementCartItemsRequest,
    ): AddOrIncrementCartItemsResponse {
        val retailer = (currentSessionInfoProvider.getIfInScope() as? RetailerSessionInfo?)?.retailer
            ?: throw notFound(message = "Retailer not found")
        val cartToken = requireRequestNotNullOrEmpty(request.cartToken) { "Missing cartToken" }.toToken<CART>()
        val sessionData = sessionDataProvider.getOrThrow()

        return AddOrIncrementCartItemsResponse(
            updateCartResponse = cartUpdater.incrementCartItems(
                cartRetailer = retailer,
                cartToken = cartToken,
                incrementItems = ValidatedIncrementItem.buildValidatedItemsFromProtos(request.items),
                updatingUserToken = UpdatingUserToken(
                    userToken = sessionData.userToken,
                    isRetailer = sessionData.isRetailer,
                    bypassPreorderViewFilter = false,
                    isRetailerInitiatedEdit = sessionData.isRetailer,
                ),
            ),
        )
    }
}
