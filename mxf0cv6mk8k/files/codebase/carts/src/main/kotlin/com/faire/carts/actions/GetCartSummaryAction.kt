package com.faire.carts.actions

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.carts.GetCartSummaryService
import com.faire.carts.proto.CartsServiceGetCartSummaryBlockingServer
import com.faire.carts.proto.GetCartSummaryRequest
import com.faire.core.logging.CriticalUserJourney.ADD_TO_CART
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagCriticalUserJourney
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.CART
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.carts.CartSummaryResponseV2
import com.faire.proto.carts.LoadStrategy
import com.faire.proto.data.UserRole.RETAILER
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes.APPLICATION_JSON
import misk.web.mediatype.MediaTypes.APPLICATION_PROTOBUF

@Singleton
@TagProductArea(CART)
@OpenForTesting
internal class GetCartSummaryAction @Inject constructor(
    private val getCartSummaryService: GetCartSummaryService,
) : WebAction, CartsServiceGetCartSummaryBlockingServer {
    @Get("/api/v2/carts/summary")
    @TagCriticalUserJourney([ADD_TO_CART])
    @ResponseContentType(APPLICATION_JSON, APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [RETAILER])
    @RequiredCapabilities([CapabilityEnum.RETAILER_USE_CART])
    @MonitorLatency
    fun getCartSummary(
        @QueryParam("brand_tokens") brandTokens: List<String>?,
        @QueryParam("is_side_cart") isSideCart: Boolean?,
        @QueryParam("load_strategy") loadStrategy: LoadStrategy?,
        @QueryParam("shipping_address_token") shippingAddressToken: String?,
    ): CartSummaryResponseV2 = GetCartSummary(
        GetCartSummaryRequest(
            brandTokens = brandTokens ?: listOf(),
            isSideCart = isSideCart,
            loadStrategy = loadStrategy,
            shippingAddressToken = shippingAddressToken,
        ),
    )

    @BackendAccess
    @UserSession(allowedRoles = [RETAILER])
    @RequiredCapabilities([CapabilityEnum.RETAILER_USE_CART])
    @LogRequest
    override fun GetCartSummary(request: GetCartSummaryRequest): CartSummaryResponseV2 {
        val validatedRequest = CartSummaryRequestValidator.validateCartSummaryRequest(
            brandTokens = request.brandTokens,
            isSideCart = request.isSideCart,
            loadStrategy = request.loadStrategy,
            shippingAddressToken = request.shippingAddressToken,
        )

        return getCartSummaryService.getCartSummary(
            brandTokens = validatedRequest.brandTokens,
            isSideCart = validatedRequest.isSideCart,
            isFaireSourceCart = false,
            includeOnlySelectedItems = false,
            loadStrategy = validatedRequest.loadStrategy,
            shippingAddressToken = validatedRequest.shippingAddressToken,
        )
    }
}
