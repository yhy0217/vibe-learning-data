package com.faire.product.api

import com.faire.api.Docs
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.core.logging.LogRequest
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.GetProductsPreviewForMessengerRequest
import com.faire.proto.data.GetProductsPreviewForMessengerResponse
import com.faire.proto.data.UserRole
import com.faire.webserver.ExtraMediaTypes
import javax.ws.rs.Consumes
import javax.ws.rs.POST
import javax.ws.rs.Path
import javax.ws.rs.Produces
import javax.ws.rs.core.MediaType

internal interface ProductMessengerPreviewApi {
    @Docs("Used by messenger to fetch product previews by tokens. Used by both retailers and brands.")
    @POST
    @Path("/get-messenger-previews")
    @Consumes(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @Produces(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.RETAILER])
    @RequiredCapabilities([CapabilityEnum.VIEW_PRODUCT])
    @EndpointPriority(priority = Priority.NORMAL)
    @LogRequest
    fun getProductsPreviewForMessenger(
        request: GetProductsPreviewForMessengerRequest,
    ): GetProductsPreviewForMessengerResponse
}
