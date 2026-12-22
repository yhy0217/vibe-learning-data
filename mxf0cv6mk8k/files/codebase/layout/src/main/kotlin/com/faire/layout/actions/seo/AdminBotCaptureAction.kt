package com.faire.layout.actions.seo

import com.faire.api.ApiException.Companion.forbidden
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.core.env.Env
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.layout.seo.BotCaptureService
import com.faire.layout.seo.CaptureBotTrafficRequest
import com.faire.layout.seo.CaptureBotTrafficResponse
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.SEO)
@OpenForTesting
internal class AdminBotCaptureAction @Inject constructor(
    private val botCaptureService: BotCaptureService,
    private val env: Env,
) : WebAction {
    @Post("/api/v3/layout/admin/seo/capture-bot-traffic")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.EXTRA_LOW)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.CAPTURE_BOT_TRAFFIC])
    @DoNotLogRequest
    fun captureBotTraffic(
        @RequestBody request: CaptureBotTrafficRequest,
    ): CaptureBotTrafficResponse {
        if (env.isProduction) {
            throw forbidden("This endpoint is only available in non-production environments")
        }
        val (html, emptyHtmlReason) = BotCaptureRequestValidator.validate(request)
        return botCaptureService.record(request.copy(html = html), emptyHtmlReason)
    }
}
