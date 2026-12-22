package com.faire.shipping.fulfillment.endpoint

import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.TokenType.BRAND
import com.faire.common.isValidTokenOf
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.shipping.fulfillment.service.FulfillmentCredentialsService
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.shipping.proto.UnlinkFulfillmentCredentialsRequest
import com.faire.shipping.proto.UnlinkFulfillmentCredentialsResponse
import com.faire.validation.annotations.EnableInputValidation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class UnlinkFulfillmentCredentialsAdminAction @Inject constructor(
    private val fulfillmentCredentialsService: FulfillmentCredentialsService,
) : WebAction {

    @Post("/api/v3/shipping/admin/fulfillment/unlink-credentials")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_VIEW_BRAND_INTEGRATIONS])
    @EndpointPriority(Priority.NORMAL)
    @EnableInputValidation
    @LogRequest
    fun unlinkCredentials(
        @RequestBody request: UnlinkFulfillmentCredentialsRequest,
    ): UnlinkFulfillmentCredentialsResponse {
        val brandTokenStr = requireRequestNotNull(request.brandToken) { "brandToken is required" }
        requireRequest(brandTokenStr.isValidTokenOf(BRAND)) { "brandToken must be a valid brand token" }
        val brandToken = brandTokenStr.toToken<BRAND>()

        val unlinkedAt = fulfillmentCredentialsService.unlink(
            brandToken = brandToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
        )
        return UnlinkFulfillmentCredentialsResponse(unlinkedAt = unlinkedAt.millis)
    }
}
