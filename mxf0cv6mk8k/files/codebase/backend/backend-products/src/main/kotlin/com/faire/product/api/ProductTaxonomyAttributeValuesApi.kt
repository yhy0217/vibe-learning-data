package com.faire.product.api

import com.faire.api.Docs
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.ProductTaxonomyAttributesAndValuesResponse
import com.faire.proto.data.UserRole
import com.faire.webserver.ExtraMediaTypes
import javax.ws.rs.GET
import javax.ws.rs.Path
import javax.ws.rs.PathParam
import javax.ws.rs.Produces
import javax.ws.rs.core.MediaType

internal interface ProductTaxonomyAttributeValuesApi {
    @GET
    @Path("/{product_token}/attribute-values")
    @Produces(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.TAXONOMY_EDITOR])
    @RequiredCapabilities([CapabilityEnum.GET_TAXONOMY_TYPES])
    @EndpointPriority(priority = Priority.LOW)
    @TagProductArea(ProductArea.TAXONOMY)
    @Docs(
        """
    This admin exclusive endpoint returns all tags of all regular sources for a product.
    It should be used only by specific callers when this information is required.
    """,
    )
    fun getProductTaxonomyAttributesAndValues(
        @PathParam("product_token") productToken: Token<PRODUCT>,
    ): ProductTaxonomyAttributesAndValuesResponse
}
