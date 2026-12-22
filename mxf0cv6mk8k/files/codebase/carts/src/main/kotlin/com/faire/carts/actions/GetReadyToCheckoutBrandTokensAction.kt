package com.faire.carts.actions

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.carts.GetReadyToCheckoutBrandTokensService
import com.faire.carts.proto.CartsServiceGetReadyToCheckoutBrandTokensBlockingServer
import com.faire.carts.proto.GetReadyToCheckoutBrandTokensRequest
import com.faire.carts.proto.GetReadyToCheckoutBrandTokensResponse
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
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
@OpenForTesting
@TagProductArea(ProductArea.CART)
internal class GetReadyToCheckoutBrandTokensAction @Inject constructor(
    private val getReadyToCheckoutBrandTokensService: GetReadyToCheckoutBrandTokensService,
) : WebAction, CartsServiceGetReadyToCheckoutBrandTokensBlockingServer {
    @BackendAccess
    @UserSession(allowedRoles = [RETAILER])
    @RequiredCapabilities([CapabilityEnum.RETAILER_USE_CART])
    @EndpointPriority(Priority.CRITICAL)
    @LogRequest
    override fun GetReadyToCheckoutBrandTokens(
        request: GetReadyToCheckoutBrandTokensRequest,
    ): GetReadyToCheckoutBrandTokensResponse {
        return GetReadyToCheckoutBrandTokensResponse(
            brandTokens = getReadyToCheckoutBrandTokensService.getReadyToCheckoutBrandTokens().map { it.id },
        )
    }
}
