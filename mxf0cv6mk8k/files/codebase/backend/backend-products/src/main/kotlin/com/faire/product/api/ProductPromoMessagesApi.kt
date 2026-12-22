package com.faire.product.api

import com.faire.api.DarkReads
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.CriticalUserJourney
import com.faire.core.logging.TagCriticalUserJourney
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.ProductPromoMessagesResponse
import com.faire.proto.data.UserRole
import com.faire.webserver.ExtraMediaTypes
import com.faire.webserver.MonitorLatency
import javax.ws.rs.GET
import javax.ws.rs.Path
import javax.ws.rs.PathParam
import javax.ws.rs.Produces
import javax.ws.rs.QueryParam
import javax.ws.rs.core.MediaType

internal interface ProductPromoMessagesApi {
    @GET
    @Path("/{product_token}/product-promo-messages")
    @DarkReads
    @TagCriticalUserJourney([CriticalUserJourney.EVALUATE])
    @Produces(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ALL])
    @TagProductArea(ProductArea.BRAND_PROMOS)
    @EndpointPriority(priority = Priority.CRITICAL)
    @MonitorLatency
    fun getProductPromoMessages(
        @PathParam("product_token") productToken: Token<PRODUCT>,
        @QueryParam("option_token") optionToken: String?,
    ): ProductPromoMessagesResponse
}
