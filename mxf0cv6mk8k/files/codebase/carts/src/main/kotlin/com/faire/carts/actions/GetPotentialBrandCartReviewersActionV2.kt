package com.faire.carts.actions

import com.faire.carts.proto.GetPotentialBrandCartReviewersRequest
import com.faire.carts.proto.GetPotentialBrandCartReviewersResponse
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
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
internal class GetPotentialBrandCartReviewersActionV2 @Inject constructor(
    private val getPotentialBrandCartReviewersAction: GetPotentialBrandCartReviewersAction,
) : WebAction {
    @Post("/api/v2/carts/{cart_token}/review/potential-reviewers")
    @RequestContentType(APPLICATION_JSON, APPLICATION_PROTOBUF)
    @ResponseContentType(APPLICATION_JSON, APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @LogRequest
    fun getPotentialBrandCartReviewers(
        @Suppress("unused") @PathParam("cart_token") cartToken: String,
        @RequestBody request: GetPotentialBrandCartReviewersRequest,
    ): GetPotentialBrandCartReviewersResponse {
        return getPotentialBrandCartReviewersAction.GetPotentialBrandCartReviewers(request)
    }
}
