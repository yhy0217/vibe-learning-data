package com.faire.product.api

import com.faire.api.Docs
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.context_panel.GetSingleProductContextPanelResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import javax.ws.rs.GET
import javax.ws.rs.Path
import javax.ws.rs.PathParam
import javax.ws.rs.Produces
import javax.ws.rs.core.MediaType

internal interface ProductContextPanelApi {
    @Docs("Returns data of a single product to be displayed in the Messenger Context Panel")
    @GET
    @Path("/context-panel/{product_token}")
    @Produces(MediaType.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.RETAILER])
    @RequiredCapabilities([CapabilityEnum.VIEW_PRODUCT])
    @EndpointPriority(priority = Priority.NORMAL)
    @TagProductArea(ProductArea.MESSENGER_CONTEXT_PANEL)
    fun getSingleProductContextPanel(
        @PathParam("product_token") productToken: Token<PRODUCT>,
    ): GetSingleProductContextPanelResponse
}
