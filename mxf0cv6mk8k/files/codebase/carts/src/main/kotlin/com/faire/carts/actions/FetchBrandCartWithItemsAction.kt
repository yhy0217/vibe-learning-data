package com.faire.carts.actions

import com.faire.api.requireRequestNotNull
import com.faire.carts.BrandCartsService
import com.faire.carts.proto.CartsServiceFetchBrandCartWithItemsBlockingServer
import com.faire.carts.proto.FetchBrandCartWithItemsRequest
import com.faire.carts.proto.FetchBrandCartWithItemsResponse
import com.faire.common.TokenType.CART
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.CART)
@OpenForTesting
internal class FetchBrandCartWithItemsAction @Inject constructor(
    private val brandCartsService: BrandCartsService,
) : WebAction, CartsServiceFetchBrandCartWithItemsBlockingServer {
    @BackendAccess
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.ALL])
    @LogRequest
    override fun FetchBrandCartWithItems(request: FetchBrandCartWithItemsRequest): FetchBrandCartWithItemsResponse {
        val cartToken = requireRequestNotNull(request.token?.toToken<CART>()) {
            "Missing cart token"
        }
        val brandCarts = brandCartsService.getBrandCartsWithFollowerReadsForTaxDetails(
            cartToken = cartToken,
            brandTokens = request.brandTokens.mapToSet { it.toToken() },
            state = request.state,
            isFaireSourceEligibleRetailer = request.isFbfBenefitsRetailer,
            includeAutoRemovedBrandCarts = request.includeAutoRemovedBrandCarts,
        )
        return FetchBrandCartWithItemsResponse(brandCarts = brandCarts)
    }
}
