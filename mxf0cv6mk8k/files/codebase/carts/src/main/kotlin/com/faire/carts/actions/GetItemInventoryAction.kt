package com.faire.carts.actions

import com.faire.api.DarkReads
import com.faire.carts.proto.CartsServiceGetItemInventoryBlockingServer
import com.faire.carts.proto.GetItemInventoryRequest
import com.faire.carts.v2.CartItemInventoryFetcher
import com.faire.core.logging.CriticalUserJourney
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagCriticalUserJourney
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.AnyServiceAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.carts.ItemInventoryResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.CART)
@OpenForTesting
internal class GetItemInventoryAction @Inject constructor(
    private val cartItemInventoryFetcher: CartItemInventoryFetcher,
) : WebAction, CartsServiceGetItemInventoryBlockingServer {
    @EndpointPriority(Priority.CRITICAL)
    @Get("/api/v2/carts/{cartToken}/item-inventory")
    @DarkReads
    @TagCriticalUserJourney([CriticalUserJourney.ADD_TO_CART])
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @MonitorLatency
    fun apiGetItemInventory(
        @PathParam cartToken: String,
        @QueryParam("brand_tokens") brandTokens: List<String>?,
    ): ItemInventoryResponse {
        return this.GetItemInventory(
            GetItemInventoryRequest(
                cartToken = cartToken,
                brandTokens = brandTokens ?: listOf(),
            ),
        )
    }

    @AnyServiceAccess
    @UserSession(allowedRoles = [UserRole.ALL])
    @LogRequest
    override fun GetItemInventory(request: GetItemInventoryRequest): ItemInventoryResponse {
        return cartItemInventoryFetcher.getItemInventory(request)
    }
}
