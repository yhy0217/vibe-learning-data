package com.faire.carts.actions

import com.faire.carts.availability.LiveUnavailableCartItemDismisser
import com.faire.carts.issues.auto_resolution.AutoResolutionRecordManager
import com.faire.carts.v2.CartAuthChecker
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.carts.AcknowledgeCartItemUpdatesRequest
import com.faire.proto.carts.AcknowledgeCartItemUpdatesResponse
import com.faire.proto.data.UserRole.RETAILER
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.PathParam
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes.APPLICATION_JSON
import misk.web.mediatype.MediaTypes.APPLICATION_PROTOBUF

@Singleton
@OpenForTesting
@TagProductArea(ProductArea.CART)
internal class AcknowledgeCartItemUpdatesAction @Inject constructor(
    private val cartAuthChecker: CartAuthChecker,
    private val autoResolutionRecordManager: AutoResolutionRecordManager,
    private val liveUnavailableCartItemDismisser: LiveUnavailableCartItemDismisser,
) : WebAction {
    @Post("/api/v2/carts/cartItem/{cartItemToken}/acknowledgeUpdates")
    @RequestContentType(APPLICATION_JSON, APPLICATION_PROTOBUF)
    @ResponseContentType(APPLICATION_JSON, APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.NORMAL)
    @UserSession(allowedRoles = [RETAILER])
    @LogRequest
    fun acknowledgeCartItemUpdates(
        @PathParam cartItemToken: Token<CART_ITEM>,
        @Suppress("UNUSED_PARAMETER") @RequestBody request: AcknowledgeCartItemUpdatesRequest,
    ): AcknowledgeCartItemUpdatesResponse {
        cartAuthChecker.assertCartItemAccess(cartItemToken)

        autoResolutionRecordManager.markResolutionRecordsForItemAsReadyForDeletion(cartItemToken)
        liveUnavailableCartItemDismisser.dismissIfLiveUnavailable(cartItemToken)
        return AcknowledgeCartItemUpdatesResponse()
    }
}
