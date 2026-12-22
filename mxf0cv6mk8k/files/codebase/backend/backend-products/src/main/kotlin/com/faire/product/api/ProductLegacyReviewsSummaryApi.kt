package com.faire.product.api

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.GetPublicBrandReviewsSummaryResponse
import com.faire.proto.data.UserRole
import com.faire.webserver.ExtraMediaTypes
import javax.ws.rs.GET
import javax.ws.rs.Path
import javax.ws.rs.PathParam
import javax.ws.rs.Produces
import javax.ws.rs.core.MediaType

internal interface ProductLegacyReviewsSummaryApi {
    @GET
    @Path("/{product_token}/reviews-summary")
    @Produces(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ALL])
    @Deprecated(message = "Use api/product/{product_token}/brand-reviews-summary instead")
    @TagProductArea(ProductArea.BRAND_REVIEWS)
    @EndpointPriority(priority = Priority.LOW)
    fun getBrandReviewsSummaryForProduct(
        @PathParam("product_token") productToken: Token<PRODUCT>,
    ): GetPublicBrandReviewsSummaryResponse
}
