package com.faire.carts.actions

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.requireRequestNotNullOrEmpty
import com.faire.carts.BrandCartsService
import com.faire.carts.sessions.CurrentSessionInfo
import com.faire.carts.sessions.RetailerSessionInfo
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.carts.RemoveBrandsFromCartRequest
import com.faire.proto.carts.RemoveBrandsFromCartResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.CART)
@OpenForTesting
internal class RemoveBrandsFromCartAction @Inject constructor(
    private val brandCartsService: BrandCartsService,
    private val currentSessionInfoProvider: ActionScopedOptional<CurrentSessionInfo>,
) : WebAction {
    @EndpointPriority(Priority.CRITICAL)
    @Post("/api/v2/carts/remove-brands-from-cart")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @MonitorLatency
    @LogRequest
    fun removeBrandsFromCart(
        @RequestBody request: RemoveBrandsFromCartRequest,
    ): RemoveBrandsFromCartResponse {
        val retailerSessionInfo = (currentSessionInfoProvider.getIfInScope() as? RetailerSessionInfo)
            ?: throw notFound(message = "Retailer not found")

        val brandTokens = requireRequestNotNullOrEmpty(request.brandTokens) { "brand_tokens must be provided" }

        brandCartsService.removeBrandsFromCart(retailerSessionInfo.retailer.cartToken!!, brandTokens.mapToSet { it.toToken() })

        return RemoveBrandsFromCartResponse()
    }
}
