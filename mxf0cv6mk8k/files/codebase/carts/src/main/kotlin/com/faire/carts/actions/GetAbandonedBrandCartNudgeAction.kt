package com.faire.carts.actions

import com.faire.api.DarkReads
import com.faire.capabilities.CapabilitiesClient
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.carts.proto.CartsServiceGetAbandonedBrandCartNudgeBlockingServer
import com.faire.carts.proto.GetAbandonedBrandCartNudgeRequest
import com.faire.carts.v2.AbandonedBrandCartNudgeManager
import com.faire.carts.v2.toAbandonedCartNudgeV2Response
import com.faire.core.logging.CriticalUserJourney
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagCriticalUserJourney
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.misk.authentication.AnyServiceAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.carts.AbandonedBrandCartNudgeResponse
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
internal class GetAbandonedBrandCartNudgeAction @Inject constructor(
    private val abandonedBrandCartNudgeManager: AbandonedBrandCartNudgeManager,
    private val sessionDataProvider: SessionDataProvider,
    private val capabilitiesClient: CapabilitiesClient,
) : WebAction, CartsServiceGetAbandonedBrandCartNudgeBlockingServer {
    @EndpointPriority(Priority.LOW)
    @Get("/api/v2/carts/{cartToken}/abandoned-brand-cart-nudge")
    @DarkReads
    @TagCriticalUserJourney([CriticalUserJourney.ADD_TO_CART])
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @MonitorLatency
    fun apiGetAbandonedBrandCartNudgeRequest(
        @PathParam cartToken: String,
    ): AbandonedBrandCartNudgeResponse {
        return this.GetAbandonedBrandCartNudge(
            GetAbandonedBrandCartNudgeRequest(
                cartToken = cartToken,
            ),
        )
    }

    @AnyServiceAccess
    @UserSession(allowedRoles = [UserRole.ALL])
    @LogRequest
    override fun GetAbandonedBrandCartNudge(request: GetAbandonedBrandCartNudgeRequest): AbandonedBrandCartNudgeResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        if (!canRetailerPlaceOrder(sessionData)) {
            return AbandonedBrandCartNudgeResponse()
        }
        return abandonedBrandCartNudgeManager.getAbandonedBrandCartNudge(request).toAbandonedCartNudgeV2Response()
    }

    private fun canRetailerPlaceOrder(sessionData: SessionData): Boolean {
        val userToken = sessionData.userToken
        val accountUserToken = sessionData.accountUserToken
        if (userToken == null || accountUserToken == null) {
            return false
        }
        return capabilitiesClient.hasCapabilities(
            userToken,
            accountUserToken,
            setOf(CapabilityEnum.RETAILER_PLACE_ORDER),
        ).capabilityResult == CapabilitiesClient.CapabilityResult.HAS_CAPABILITIES
    }
}
