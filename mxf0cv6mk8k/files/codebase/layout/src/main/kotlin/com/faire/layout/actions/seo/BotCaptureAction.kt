package com.faire.layout.actions.seo

import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.seo.BotCaptureService
import com.faire.layout.seo.CaptureBotTrafficRequest
import com.faire.layout.seo.CaptureBotTrafficResponse
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.SEO)
@OpenForTesting
internal class BotCaptureAction @Inject constructor(
    private val botCaptureService: BotCaptureService,
) : WebAction {
    @Post("/api/v3/layout/seo/capture-bot-traffic")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.EXTRA_LOW)
    @Authenticated(services = ["web-proxy-visitor"])
    @DoNotLogRequest
    fun captureBotTraffic(
        @RequestBody request: CaptureBotTrafficRequest,
    ): CaptureBotTrafficResponse {
        val (html, emptyHtmlReason) = BotCaptureRequestValidator.validate(request)
        return botCaptureService.record(request.copy(html = html), emptyHtmlReason)
    }
}
