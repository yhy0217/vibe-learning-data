package com.faire.carts.actions

import com.faire.api.DarkReads
import com.faire.api.Docs
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.carts.proto.CartsServiceGetBrandsInCartBlockingServer
import com.faire.carts.proto.GetBrandsInCartRequest
import com.faire.carts.v2.CartBrandsFetcher
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.AnyServiceAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.carts.GetBrandsInCartResponse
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
internal class GetBrandsInCartAction @Inject constructor(
    private val cartBrandsFetcher: CartBrandsFetcher,
) : WebAction, CartsServiceGetBrandsInCartBlockingServer {
    @EndpointPriority(Priority.LOW)
    @Get("/api/v2/carts/{cartToken}/brands")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @RequiredCapabilities([CapabilityEnum.RETAILER_USE_CART])
    @DarkReads
    @MonitorLatency
    @Docs("Retrieves the list of brands in the cart, and their insider status")
    fun getBrandsInCart(
        @PathParam cartToken: String,
        @QueryParam("brand_tokens") brandTokens: List<String>?,
    ): GetBrandsInCartResponse {
        return GetBrandsInCart(
            GetBrandsInCartRequest(
                cartToken = cartToken,
                brandTokens = brandTokens ?: listOf(),
            ),
        )
    }

    @AnyServiceAccess
    @UserSession(allowedRoles = [UserRole.ALL])
    @LogRequest
    override fun GetBrandsInCart(request: GetBrandsInCartRequest): GetBrandsInCartResponse {
        return cartBrandsFetcher.getBrandsInCart(request)
    }
}
