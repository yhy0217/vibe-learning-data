package com.faire.carts.actions

import com.faire.api.DarkReads
import com.faire.api.Docs
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.carts.v2.CartAuthChecker
import com.faire.carts.v2.CartBrandsFetcher
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.carts.GetBrandsInCartWithTotalsResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.CART)
@OpenForTesting
internal class GetBrandsInCartWithTotalsAction @Inject constructor(
    private val cartAuthChecker: CartAuthChecker,
    private val cartBrandFetcher: CartBrandsFetcher,
) : WebAction {
    @EndpointPriority(Priority.LOW)
    @Get("/api/v2/carts/{cartToken}/brands-with-totals")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @RequiredCapabilities([CapabilityEnum.RETAILER_USE_CART])
    @DarkReads
    @Docs("Retrieves the list of brands in the cart, their totals and their profile image")
    fun getBrandsInCartWithTotals(@PathParam cartToken: String): GetBrandsInCartWithTotalsResponse {
        cartAuthChecker.assertCartAccess(cartToken.toToken())
        return cartBrandFetcher.getBrandsInCartWithTotals(cartToken.toToken())
    }
}
