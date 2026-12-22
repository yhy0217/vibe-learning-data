package com.faire.product.api

import com.faire.api.DarkReads
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.GetProductBrandReviewsSummaryResponse
import com.faire.proto.data.UserRole
import com.faire.webserver.ExtraMediaTypes
import javax.ws.rs.GET
import javax.ws.rs.Path
import javax.ws.rs.PathParam
import javax.ws.rs.Produces
import javax.ws.rs.core.MediaType

internal interface ProductBrandReviewsSummaryApi {
    @GET
    @Path("/{product_token}/brand-reviews-summary")
    @Produces(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @DarkReads
    @UserSession(allowedRoles = [UserRole.ALL])
    @TagProductArea(ProductArea.BRAND_REVIEWS)
    @EndpointPriority(priority = Priority.NORMAL)
    fun getReviewsSummaryForProductAndBrand(
        @PathParam("product_token") productToken: Token<PRODUCT>,
    ): GetProductBrandReviewsSummaryResponse
}
