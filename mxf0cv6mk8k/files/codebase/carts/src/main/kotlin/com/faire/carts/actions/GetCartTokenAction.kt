package com.faire.carts.actions

import com.faire.BaseUrlSubdomain
import com.faire.api.DarkReads
import com.faire.api.Subdomain
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.carts.sessions.CurrentSessionInfo
import com.faire.carts.sessions.RetailerSessionInfo
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.carts.CartTokenResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@OpenForTesting
@TagProductArea(ProductArea.CART)
internal class GetCartTokenAction @Inject constructor(
    private val currentSessionInfoProvider: ActionScopedOptional<CurrentSessionInfo>,
) : WebAction {
    @Get("/api/cart/token")
    @DarkReads
    @EndpointPriority(Priority.CRITICAL)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @RequiredCapabilities([CapabilityEnum.RETAILER_USE_CART])
    @Subdomain(BaseUrlSubdomain.CARTS)
    fun getCartToken(): CartTokenResponse {
        val currentSessionInfo = currentSessionInfoProvider.getOrThrow() as RetailerSessionInfo
        val cartToken = currentSessionInfo.retailer.cartToken!!.id
        return CartTokenResponse(cartToken)
    }
}
