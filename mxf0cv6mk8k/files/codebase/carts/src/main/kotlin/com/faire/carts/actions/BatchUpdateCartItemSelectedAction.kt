package com.faire.carts.actions

import com.faire.api.requireRequestNotNull
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.carts.CartItemService
import com.faire.carts.sessions.CurrentSessionInfo
import com.faire.carts.sessions.RetailerSessionInfo
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.CriticalUserJourney.CHECKOUT
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagCriticalUserJourney
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.carts.BatchUpdateCartItemSelectedRequest
import com.faire.proto.carts.BatchUpdateCartItemSelectedResponse
import com.faire.proto.data.UserRole.RETAILER
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Patch
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes.APPLICATION_JSON
import misk.web.mediatype.MediaTypes.APPLICATION_PROTOBUF

/**
 * Updates the `selected` field of a batch of cart items.
 * Refer to https://app.notion.com/p/faire/Intent-based-cart-mutation-APIs-3722efb5c25a800d9124d48035fb9e7a
 */
@Singleton
@TagProductArea(ProductArea.CART)
@OpenForTesting
internal class BatchUpdateCartItemSelectedAction @Inject constructor(
    private val cartItemService: CartItemService,
    private val currentSessionInfoProvider: ActionScopedOptional<CurrentSessionInfo>,
) : WebAction {
    @Patch("/api/v2/cart_items/selected")
    @TagCriticalUserJourney([CHECKOUT])
    @RequestContentType(APPLICATION_JSON, APPLICATION_PROTOBUF)
    @ResponseContentType(APPLICATION_JSON, APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [RETAILER])
    @RequiredCapabilities([CapabilityEnum.RETAILER_USE_CART])
    @MonitorLatency
    @LogRequest
    fun apiBatchUpdateCartItemsSelected(
        @RequestBody request: BatchUpdateCartItemSelectedRequest,
    ): BatchUpdateCartItemSelectedResponse {
        val selectedByCartItemToken = BatchUpdateCartItemSelectedRequestValidator.validateAndGetSelectedByCartItemToken(request)
        val currentSessionInfo = currentSessionInfoProvider.getOrThrow() as RetailerSessionInfo
        val cartToken = requireRequestNotNull(currentSessionInfo.retailer.cartToken) { "retailer has no cart" }

        cartItemService.updateCartItemSelection(
            cartToken = cartToken,
            selectedByCartItemToken = selectedByCartItemToken,
        )

        return BatchUpdateCartItemSelectedResponse()
    }
}
