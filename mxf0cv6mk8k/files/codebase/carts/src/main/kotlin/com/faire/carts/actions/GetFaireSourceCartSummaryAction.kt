package com.faire.carts.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.carts.GetFaireSourceCartSummaryService
import com.faire.carts.proto.CartsServiceGetFaireSourceCartSummaryBlockingServer
import com.faire.common.toToken
import com.faire.core.logging.CriticalUserJourney.ADD_TO_CART
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagCriticalUserJourney
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.CART
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.carts.CartSummaryResponseV2
import com.faire.proto.carts.GetFaireSourceCartSummaryRequest
import com.faire.proto.data.UserRole.RETAILER
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes.APPLICATION_JSON
import misk.web.mediatype.MediaTypes.APPLICATION_PROTOBUF

@Singleton
@TagProductArea(CART)
@OpenForTesting
internal class GetFaireSourceCartSummaryAction @Inject constructor(
    private val getFaireSourceCartSummaryService: GetFaireSourceCartSummaryService,
) : WebAction,
    CartsServiceGetFaireSourceCartSummaryBlockingServer {
    @Post("/api/v2/carts/faire-source-cart/summary")
    @TagCriticalUserJourney([ADD_TO_CART])
    @RequestContentType(APPLICATION_JSON, APPLICATION_PROTOBUF)
    @ResponseContentType(APPLICATION_JSON, APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [RETAILER])
    @RequiredCapabilities([CapabilityEnum.RETAILER_USE_CART])
    @MonitorLatency
    @LogRequest
    fun getFaireSourceCartSummary(
        @RequestBody request: GetFaireSourceCartSummaryRequest,
    ): CartSummaryResponseV2 = GetFaireSourceCartSummary(request)

    @BackendAccess
    @UserSession(allowedRoles = [RETAILER])
    @RequiredCapabilities([CapabilityEnum.RETAILER_USE_CART])
    @LogRequest
    override fun GetFaireSourceCartSummary(request: GetFaireSourceCartSummaryRequest): CartSummaryResponseV2 {
        if (request.brandTokens.isEmpty()) throw badRequest("No brand tokens provided in request")

        return getFaireSourceCartSummaryService.getFaireSourceCartSummary(
            brandTokens = request.brandTokens.map { it.toToken() },
            includeOnlySelectedItems = request.includeOnlySelectedItems ?: false,
        )
    }
}
