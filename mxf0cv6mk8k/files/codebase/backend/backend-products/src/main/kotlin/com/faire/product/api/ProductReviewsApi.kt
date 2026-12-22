package com.faire.product.api

import com.faire.api.DarkReads
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.BrandReviewsSortBy
import com.faire.proto.data.GetBrandReviewsResponse
import com.faire.proto.data.SortOrder
import com.faire.proto.data.UserRole
import javax.ws.rs.GET
import javax.ws.rs.Path
import javax.ws.rs.PathParam
import javax.ws.rs.QueryParam

internal interface ProductReviewsApi {
    @GET
    @Path("/{product_token}/reviews")
    @DarkReads
    @UserSession(allowedRoles = [UserRole.ALL])
    @TagProductArea(ProductArea.BRAND_REVIEWS)
    @EndpointPriority(priority = Priority.LOW)
    fun getBrandReviewsForProduct(
        @PathParam("product_token") productToken: Token<PRODUCT>,
        @QueryParam("requestedSortOrder") requestedSortOrder: SortOrder?,
        @QueryParam("sortBy") requestedSortBy: BrandReviewsSortBy?,
        @QueryParam("page") requestedPage: Int?,
        @QueryParam("pageSize") requestedPageSize: Int?,
        @QueryParam("rating") requestedRating: Int?,
        @QueryParam("viewAsRetailer") viewAsRetailer: Boolean?,
    ): GetBrandReviewsResponse
}
