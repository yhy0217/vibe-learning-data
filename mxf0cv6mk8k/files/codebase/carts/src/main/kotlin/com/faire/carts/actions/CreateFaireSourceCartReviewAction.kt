package com.faire.carts.actions

import com.faire.api.ApiException.Companion.unauthorized
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.carts.proto.CreateFaireSourceCartReviewRequest
import com.faire.carts.proto.CreateFaireSourceCartReviewResponse
import com.faire.carts.v2.CartReviewRequest
import com.faire.carts.v2.CartReviewService
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes.APPLICATION_JSON
import misk.web.mediatype.MediaTypes.APPLICATION_PROTOBUF

@Singleton
@OpenForTesting
@TagProductArea(ProductArea.CART_COLLABORATION)
internal class CreateFaireSourceCartReviewAction @Inject constructor(
    private val cartReviewService: CartReviewService,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction {
    @Post("/api/v2/carts/faire-source-review")
    @RequestContentType(APPLICATION_JSON, APPLICATION_PROTOBUF)
    @ResponseContentType(APPLICATION_JSON, APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @RequiredCapabilities([CapabilityEnum.RETAILER_USE_CART])
    @DoNotLogRequest
    fun createFaireSourceCartReview(
        @RequestBody request: CreateFaireSourceCartReviewRequest,
    ): CreateFaireSourceCartReviewResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        val retailerToken = sessionData.retailerToken ?: throw unauthorized()
        val userToken = sessionData.userToken ?: throw unauthorized()

        cartReviewService.createReview(
            retailerToken = retailerToken,
            userToken = userToken,
            request = CartReviewRequest.FaireSource.create(request),
        )

        return CreateFaireSourceCartReviewResponse()
    }
}
