package com.faire.carts.actions

import com.faire.carts.proto.CartsServiceCreateBrandCartReviewRequestBlockingServer
import com.faire.carts.proto.CreateBrandCartReviewRequestEventShadowRequest
import com.faire.carts.proto.CreateBrandCartReviewRequestEventShadowResponse
import com.faire.carts.v2.CartsBrandCartReviewService
import com.faire.common.toToken
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@OpenForTesting
@TagProductArea(ProductArea.CART)
@Deprecated("This action is deprecated in favor of CreateBrandCartReviewRequestsAction supporting multi-brand")
internal class CreateBrandCartReviewRequestAction @Inject constructor(
    private val brandCartReviewService: CartsBrandCartReviewService,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction, CartsServiceCreateBrandCartReviewRequestBlockingServer {
    @BackendAccess
    @UserSession(allowedRoles = [UserRole.ALL])
    @DoNotLogRequest
    override fun CreateBrandCartReviewRequest(
        request: CreateBrandCartReviewRequestEventShadowRequest,
    ): CreateBrandCartReviewRequestEventShadowResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        val retailerToken = sessionData.retailerToken!!
        val userToken = sessionData.userToken!!

        validateBrandCartReviewCreationRequest(request)

        brandCartReviewService.createBrandCartReviewRequest(
            cartToken = request.cartToken!!.toToken(),
            brandTokens = listOf(request.brandToken!!.toToken()),
            retailerToken = retailerToken,
            userToken = userToken,
            request = request.request!!,
        )

        return CreateBrandCartReviewRequestEventShadowResponse()
    }

    private fun validateBrandCartReviewCreationRequest(request: CreateBrandCartReviewRequestEventShadowRequest) {
        requireNotNull(request.cartToken) { "cartToken is required" }
        requireNotNull(request.brandToken) { "brandToken is required" }
        requireNotNull(request.request) { "request is required" }
    }
}
