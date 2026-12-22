package com.faire.product.api

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.LogRequest
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.RearrangeProductsRequest
import com.faire.proto.data.UserRole
import com.faire.webserver.ExtraMediaTypes
import javax.ws.rs.Consumes
import javax.ws.rs.POST
import javax.ws.rs.Path
import javax.ws.rs.PathParam
import javax.ws.rs.Produces
import javax.ws.rs.core.MediaType

internal interface RearrangeProductsApi {
    @POST
    @Path("/{brand_token}/rearrange-products")
    @Consumes(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @Produces(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @EndpointPriority(priority = Priority.NORMAL)
    @LogRequest
    fun rearrangeProducts(
        @PathParam("brand_token") brandToken: Token<BRAND>,
        productArrangement: RearrangeProductsRequest,
    )
}
