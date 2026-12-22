package com.faire.carts.actions

import com.faire.carts.logging.CartSizePerformanceTracker
import com.faire.carts.logging.CartSizePerformanceTracker.CartResources.UPDATE_CART
import com.faire.carts.sessions.CurrentSessionInfo
import com.faire.carts.sessions.RetailerSessionInfo
import com.faire.carts.v2.CartUpdater
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.CriticalUserJourney.ADD_TO_CART
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagCriticalUserJourney
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.core.time.Clock
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.carts.UpdateCartResponseV2
import com.faire.proto.data.UserRole.RETAILER
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.PathParam
import misk.web.Put
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes.APPLICATION_JSON
import misk.web.mediatype.MediaTypes.APPLICATION_PROTOBUF

@Singleton
@TagProductArea(ProductArea.CART)
@OpenForTesting
internal class UpdateCartV2Action @Inject constructor(
    private val cartSizePerformanceTracker: CartSizePerformanceTracker,
    private val cartUpdater: CartUpdater,
    private val clock: Clock,
    private val currentSessionInfoProvider: ActionScopedOptional<CurrentSessionInfo>,
) : WebAction {
    @Put("/api/v2/carts/{cartToken}")
    @TagCriticalUserJourney([ADD_TO_CART])
    @RequestContentType(APPLICATION_JSON, APPLICATION_PROTOBUF)
    @ResponseContentType(APPLICATION_JSON, APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [RETAILER])
    @MonitorLatency
    @LogRequest
    fun apiUpdateCart(
        @PathParam cartToken: Token<CART>,
        @RequestBody request: UpdateCartRequestV2,
    ): UpdateCartResponseV2 {
        val startTime = clock.currentTimeMillis()
        TokenOnlyCartItemUpdateValidator.validate(request.items)

        val retailer = (currentSessionInfoProvider.getIfInScope() as? RetailerSessionInfo?)?.retailer

        val response = cartUpdater.updateCart(
            cartToken = cartToken,
            cartRetailer = retailer,
            cartItemsForUpdate = request.items,
            brandCartsForUpdate = request.brandCarts,
            requestedShipDates = request.requestedShipDates,
        )

        cartSizePerformanceTracker.track(
            numBrandCarts = response.brandCarts.size,
            numCartItems = response.brandCarts.sumOf { it.cartItems.size },
            duration = clock.currentTimeMillis() - startTime,
            resource = UPDATE_CART,
        )

        return response
    }
}
