package com.faire.product.api

import com.faire.api.Docs
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.GetMarketplaceArrangementProductsResponse
import com.faire.proto.data.UserRole
import javax.ws.rs.GET
import javax.ws.rs.Path
import javax.ws.rs.PathParam
import javax.ws.rs.Produces
import javax.ws.rs.QueryParam
import javax.ws.rs.core.MediaType.APPLICATION_JSON

internal interface MarketplaceArrangementApi {
    @TagProductArea(ProductArea.BRAND_SHOP_PAGE)
    @Docs("This endpoint returns the brand's catalog as seen by retailers on their shop page.")
    @GET
    @Path("/{brandToken}/marketplace-arrangement")
    @Produces(APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER_EDITOR, UserRole.MAKER, UserRole.CUSTOMER_SUPPORT, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    @EndpointPriority(priority = Priority.LOW)
    fun marketplaceArrangement(
        @PathParam("brandToken") brandToken: Token<BRAND>,
        @QueryParam("query") query: String?,
        @QueryParam("pageNumber") pageNumber: Int?,
        @QueryParam("pageSize") pageSize: Int?,
    ): GetMarketplaceArrangementProductsResponse
}
