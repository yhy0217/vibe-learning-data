package com.faire.carts.actions

import com.faire.api.DarkReads
import com.faire.carts.proto.CartsServiceGetAbandonedBrandCartNudgeV3BlockingServer
import com.faire.carts.proto.GetAbandonedBrandCartNudgeRequest
import com.faire.carts.proto.GetAbandonedBrandCartNudgeV3Request
import com.faire.carts.v2.AbandonedBrandCartNudgeManager
import com.faire.carts.v2.toAbandonedBrandCartNudgeV3Response
import com.faire.core.logging.CriticalUserJourney
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagCriticalUserJourney
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.AnyServiceAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.carts.GetAbandonedBrandCartNudgeV3Response
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.CART)
@OpenForTesting
internal class GetAbandonedCartNudgeActionV3 @Inject constructor(
    private val abandonedBrandCartNudgeManager: AbandonedBrandCartNudgeManager,
) : WebAction, CartsServiceGetAbandonedBrandCartNudgeV3BlockingServer {
    @EndpointPriority(Priority.LOW)
    @Get("/api/v3/carts/{cartToken}/abandoned-brand-cart-nudge")
    @DarkReads
    @TagCriticalUserJourney([CriticalUserJourney.ADD_TO_CART])
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @MonitorLatency
    fun apiGetAbandonedBrandCartNudgeV3(
        @PathParam cartToken: String,
    ): GetAbandonedBrandCartNudgeV3Response {
        return this.GetAbandonedBrandCartNudgeV3(
            GetAbandonedBrandCartNudgeV3Request(
                cartToken = cartToken,
            ),
        )
    }

    @AnyServiceAccess
    @UserSession(allowAnyRole = true)
    @LogRequest
    override fun GetAbandonedBrandCartNudgeV3(
        request: GetAbandonedBrandCartNudgeV3Request,
    ): GetAbandonedBrandCartNudgeV3Response {
        return abandonedBrandCartNudgeManager.getAbandonedBrandCartNudge(
            GetAbandonedBrandCartNudgeRequest(cartToken = request.cartToken),
        ).toAbandonedBrandCartNudgeV3Response()
    }
}
