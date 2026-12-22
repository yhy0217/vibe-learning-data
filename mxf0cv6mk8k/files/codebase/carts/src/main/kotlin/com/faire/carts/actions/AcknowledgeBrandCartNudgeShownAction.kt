package com.faire.carts.actions

import com.faire.carts.proto.AcknowledgeBrandCartNudgedRequest
import com.faire.carts.proto.AcknowledgeBrandCartNudgedShadowRequest
import com.faire.carts.proto.CartsServiceAcknowledgeBrandCartNudgedBlockingServer
import com.faire.carts.v2.AbandonedBrandCartNudgeManager
import com.faire.common.toToken
import com.faire.core.logging.CriticalUserJourney
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagCriticalUserJourney
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.AnyServiceAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.carts.AcknowledgeBrandCartNudgedResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.PathParam
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.CART)
@OpenForTesting
internal class AcknowledgeBrandCartNudgeShownAction @Inject constructor(
    private val abandonedBrandCartNudgeManager: AbandonedBrandCartNudgeManager,
) : WebAction, CartsServiceAcknowledgeBrandCartNudgedBlockingServer {
    @EndpointPriority(Priority.LOW)
    @Post("/api/v2/carts/{cartToken}/brand-cart-nudge-shown")
    @TagCriticalUserJourney([CriticalUserJourney.ADD_TO_CART])
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @LogRequest
    fun apiAcknowledgeBrandCartNudgeShown(
        @PathParam cartToken: String,
        @RequestBody request: AcknowledgeBrandCartNudgedRequest,
    ): AcknowledgeBrandCartNudgedResponse {
        return this.AcknowledgeBrandCartNudged(
            AcknowledgeBrandCartNudgedShadowRequest(
                cartToken = cartToken,
                request = request,
            ),
        )
    }

    // NOTE that the RPC version of this method only exists for the purpose of migration. After migration is done, this
    // method can be removed.
    @AnyServiceAccess
    @UserSession(allowedRoles = [UserRole.ALL])
    @LogRequest
    override fun AcknowledgeBrandCartNudged(
        request: AcknowledgeBrandCartNudgedShadowRequest,
    ): AcknowledgeBrandCartNudgedResponse {
        return abandonedBrandCartNudgeManager.acknowledgeBrandCartNudged(request.cartToken!!.toToken(), request.request!!)
    }
}
