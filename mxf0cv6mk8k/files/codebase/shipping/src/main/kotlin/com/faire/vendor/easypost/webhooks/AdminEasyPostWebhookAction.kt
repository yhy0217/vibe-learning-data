package com.faire.vendor.easypost.webhooks

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.core.env.Env
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.proto.easypost.AdminCreateAndHandleEasyPostTrackerEventRequest
import com.faire.proto.easypost.AdminCreateAndHandleEasyPostTrackerEventResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class AdminEasyPostWebhookAction @Inject constructor(
    private val easyPostWebhookService: EasyPostWebhookService,
    private val env: Env,
) : WebAction {
    @Post("/api/v3/shipping/admin/easy-post/tracker-event-webhook")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.GET_SHIPPING_LABEL])
    @LogRequest
    fun createAndHandleTrackerEvent(
        @RequestBody request: AdminCreateAndHandleEasyPostTrackerEventRequest,
    ): AdminCreateAndHandleEasyPostTrackerEventResponse {
        require(env.isStagingOrPrereleaseOrTest) {
            "This endpoint is only available in staging, prerelease, or test environments."
        }

        requireNotNull(request.easyPostTrackerEvent) {
            "easyPostTrackerEvent is required"
        }

        val isSuccess = easyPostWebhookService.handleTrackerEvent(request.easyPostTrackerEvent!!)
        return AdminCreateAndHandleEasyPostTrackerEventResponse(isSuccess = isSuccess)
    }
}
