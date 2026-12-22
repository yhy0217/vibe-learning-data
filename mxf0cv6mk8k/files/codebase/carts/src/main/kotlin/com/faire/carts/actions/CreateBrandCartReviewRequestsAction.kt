package com.faire.carts.actions

import com.faire.api.requireRequest
import com.faire.carts.proto.CreateBrandCartReviewRequestEventRequest
import com.faire.carts.proto.CreateBrandCartReviewRequestEventShadowResponse
import com.faire.carts.v2.CartsBrandCartReviewService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.PathParam
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes.APPLICATION_JSON
import misk.web.mediatype.MediaTypes.APPLICATION_PROTOBUF

@Singleton
@OpenForTesting
@TagProductArea(ProductArea.CART)
internal class CreateBrandCartReviewRequestsAction @Inject constructor(
    private val brandCartReviewService: CartsBrandCartReviewService,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction {
    @Post("/api/v2/carts/{cart_token}/review/request")
    @RequestContentType(APPLICATION_JSON, APPLICATION_PROTOBUF)
    @ResponseContentType(APPLICATION_JSON, APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @DoNotLogRequest
    fun createBrandCartReviewRequest(
        @PathParam("cart_token") cartToken: String,
        @RequestBody request: CreateBrandCartReviewRequestEventRequest,
    ): CreateBrandCartReviewRequestEventShadowResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        val retailerToken = sessionData.retailerToken!!
        val userToken = sessionData.userToken!!

        return this.CreateBrandCartReviewRequest(
            retailerToken = retailerToken,
            userToken = userToken,
            cartToken = cartToken.toToken(),
            request = request,
        )
    }

    fun CreateBrandCartReviewRequest(
        retailerToken: Token<RETAILER>,
        userToken: Token<USER>,
        cartToken: Token<CART>,
        request: CreateBrandCartReviewRequestEventRequest,
    ): CreateBrandCartReviewRequestEventShadowResponse {
        val brandTokens = request.brandTokens.map { it.toToken<BRAND>() }

        requireRequest(brandTokens.isNotEmpty()) { "Must provide brand tokens" }

        brandCartReviewService.createBrandCartReviewRequest(
            cartToken = cartToken,
            brandTokens = request.brandTokens.map { it.toToken() },
            retailerToken = retailerToken,
            userToken = userToken,
            request = request,
        )

        return CreateBrandCartReviewRequestEventShadowResponse()
    }
}
